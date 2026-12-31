package dev.recall.mod;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.SharedSuggestionProvider;
import com.mojang.brigadier.context.CommandContext;
import dev.recall.core.Protocol;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;

/**
 * {@code /studymode}: opens the book. {@code book} puts a Study Book in your inventory (single player
 * only, since this is a client mod; on a server it opens the book). {@code study} picks what to
 * study, {@code toggle} switches Study Mode, {@code settings} opens the settings.
 */
public final class StudyCommand {
    private static final String TAG = "recall_book";
    /** Screens opened by a command wait a tick, or closing the chat would close them too. */
    private static Supplier<Screen> toOpen;

    private StudyCommand() {
    }

    static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> register(dispatcher));
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!level.isClientSide() || !isStudyBook(player.getItemInHand(hand))) return InteractionResult.PASS;
            Minecraft.getInstance().gui.setScreen(new RecallBook(null));
            // FAIL on the client: nothing is sent, so the server doesn't open the plain book over ours.
            return InteractionResult.FAIL;
        });
    }

    private static void register(CommandDispatcher<FabricClientCommandSource> d) {
        d.register(literal("studymode")
                .executes(c -> open(() -> new RecallBook(null)))
                .then(literal("book").executes(StudyCommand::book))
                .then(literal("study")
                        .executes(c -> {
                            c.getSource().sendFeedback(Component.literal("Studying: " + studying()
                                    + ". /studymode study <subject> picks one, /studymode study all brings them all back."));
                            return 1;
                        })
                        .then(argument("subject", StringArgumentType.greedyString())
                                .suggests((c, b) -> {
                                    List<String> options = new ArrayList<>(subjects());
                                    options.add("all");
                                    return SharedSuggestionProvider.suggest(options, b);
                                })
                                .executes(StudyCommand::study)))
                .then(literal("toggle").executes(c -> setEnabled(c, !RecallClient.link().settings().enabled)))
                .then(literal("settings").executes(c -> open(() -> new StudySettings(null)))));
    }

    /** What's being studied now, for /studymode study with nothing after it. */
    private static String studying() {
        List<String> on = new ArrayList<>();
        for (String s : subjects()) if (!RecallClient.link().settings().paused(s)) on.add(s);
        return on.isEmpty() ? "nothing" : String.join(", ", on);
    }
    private static List<String> subjects() {
        List<String> out = new ArrayList<>();
        Protocol.Book b = RecallClient.link().lastBook();
        if (b != null) for (Protocol.Subject s : b.subjects) out.add(s.name);
        return out;
    }

    /** Study one subject (pausing the rest), or all of them. Matches whole names first, then any part of a name. */
    private static int study(CommandContext<FabricClientCommandSource> c) {
        String want = StringArgumentType.getString(c, "subject").strip();
        List<String> all = subjects();
        if (want.equalsIgnoreCase("all")) {
            Protocol.Settings s = RecallClient.copy(RecallClient.link().settings());
            s.pausedSubjects = new ArrayList<>();
            save(s);
            c.getSource().sendFeedback(Component.literal("Studying every subject."));
            return 1;
        }
        String match = null;
        for (String s : all) if (s.equalsIgnoreCase(want)) match = s;
        if (match == null) {
            for (String s : all) {
                if (s.toLowerCase(java.util.Locale.ROOT).contains(want.toLowerCase(java.util.Locale.ROOT))) {
                    match = s;
                    break;
                }
            }
        }
        if (match == null) {
            c.getSource().sendError(Component.literal("No subject called \"" + want + "\". You have: " + String.join(", ", all)));
            return 0;
        }
        Protocol.Settings s = RecallClient.copy(RecallClient.link().settings());
        s.pausedSubjects = new ArrayList<>();
        for (String other : all) if (!other.equals(match)) s.pausedSubjects.add(other);
        save(s);
        c.getSource().sendFeedback(Component.literal("Only studying " + match + ". /studymode study all brings the rest back."));
        return 1;
    }

    /** Turns one subject on or off in these settings. */
    static void setPaused(Protocol.Settings s, String subject, boolean paused) {
        List<String> l = s.pausedSubjects == null ? new ArrayList<>() : new ArrayList<>(s.pausedSubjects);
        l.remove(subject);
        if (paused) l.add(subject);
        s.pausedSubjects = l;
    }

    private static void save(Protocol.Settings s) {
        RecallClient.link().saveSettings(s);
        RecallClient.link().refill(ServerLink.currentServer());
        RecallClient.link().refreshBook(b -> {});
    }

    private static int open(Supplier<Screen> screen) {
        toOpen = screen;
        return 1;
    }

    /** From the client tick: open a screen a command asked for. */
    static void tick(Minecraft mc) {
        if (toOpen == null || mc.gui.screen() != null) return;
        Supplier<Screen> s = toOpen;
        toOpen = null;
        Screen screen = s.get();
        if (screen != null) mc.gui.setScreen(screen);
    }

    private static int setEnabled(CommandContext<FabricClientCommandSource> c, boolean on) {
        Protocol.Settings s = RecallClient.copy(RecallClient.link().settings());
        s.enabled = on;
        RecallClient.link().saveSettings(s);
        if (!on) CardSession.drop();
        c.getSource().sendFeedback(Component.literal("Study Mode " + (on ? "on" : "off")));
        return 1;
    }

    public static boolean isStudyBook(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(TAG);
    }

    /** In single player: a Study Book item. On a server (where a client mod can't give items): the book opens. */
    private static int book(CommandContext<FabricClientCommandSource> c) {
        Minecraft mc = c.getSource().getClient();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return open(() -> new RecallBook(null));
        if (mc.player.getInventory().getFreeSlot() < 0) {
            c.getSource().sendError(Component.literal("Your inventory is full. Make room for the Study Book."));
            return 0;
        }
        UUID id = mc.player.getUUID();
        ItemStack stack = makeBook(RecallClient.link().lastBook());
        server.execute(() -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) return;
            p.getInventory().add(stack);
        });
        c.getSource().sendFeedback(Component.literal("Here's your Study Book. Use it to open the book."));
        return 1;
    }

    /** A written book named Study Book, marked so using it opens the real book. Its pages are a snapshot. */
    private static ItemStack makeBook(Protocol.Book b) {
        List<Filterable<Component>> pages = new ArrayList<>();
        if (b == null) {
            pages.add(Filterable.passThrough(Component.literal("Study Mode\n\nUse this book to open your study book.")));
        } else {
            StringBuilder first = new StringBuilder("Study Mode\n\n");
            first.append("Mastered: ").append(b.level).append(" / ").append(b.total).append('\n');
            first.append("Due now: ").append(b.due).append('\n');
            first.append("Today: ").append(b.reviewedToday).append('\n');
            first.append("Streak: ").append(b.streakDays).append(" days\n\n");
            first.append("Use the book to see it all.");
            pages.add(Filterable.passThrough(Component.literal(first.toString())));
            for (Protocol.Subject s : b.subjects) {
                StringBuilder page = new StringBuilder(s.name).append("\n\n");
                int lines = 0;
                for (Protocol.Topic t : s.topics) {
                    for (Protocol.Item it : t.items) {
                        if (lines++ >= 10) break;
                        page.append(it.ticked ? "☑ " : "☐ ").append(it.prompt).append('\n');
                    }
                }
                pages.add(Filterable.passThrough(Component.literal(page.toString())));
                if (pages.size() >= 50) break;
            }
        }
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(Filterable.passThrough("Study Book"), "Study Mode", 0, pages, true));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Study Book").withStyle(ChatFormatting.AQUA));
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(TAG, true);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }
}
