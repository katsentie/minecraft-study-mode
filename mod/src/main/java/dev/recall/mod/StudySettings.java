package dev.recall.mod;

import net.minecraft.util.Util;
import dev.recall.core.Protocol;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Plain options screen, laid out like the game's own (two columns of buttons). Mod Menu's config
 * button opens this. Everything here is also in the book.
 */
public final class StudySettings extends Screen {
    private static final List<Integer> HOLD = List.of(5, 10, 15, 20, 25, 30, 45, 60);
    private static final boolean WINDOWS = Voice.WINDOWS;

    private final Screen parent;
    private Protocol.AiInfo ai;
    private String status = "";
    /** Waiting for a sign-in to finish: the AI is looked for again every few seconds. */
    private boolean signingIn;
    private int pollTicks;
    /** Section headings: text and y. */
    private final List<Object[]> headings = new java.util.ArrayList<>();

    public StudySettings(Screen parent) {
        super(Component.literal("Study Mode Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        if (ai == null) RecallClient.link().ai(false, a -> {
            ai = a;
            rebuildWidgets();
        });
        headings.clear();
        Protocol.Settings s = RecallClient.link().settings();
        int x1 = width / 2 - 155;
        int x2 = width / 2 + 5;
        int y = 30;

        addRenderableWidget(CycleButton.onOffBuilder(s.enabled)
                .withTooltip(v -> Tooltip.create(Component.literal("Off turns the whole mod off.")))
                .create(width / 2 - 75, y, 150, 20, Component.literal("Study Mode"), (b, v) -> change(x -> x.enabled = v)));
        y += 30;

        headings.add(new Object[]{"When questions appear", y});
        y += 12;
        addRenderableWidget(CycleButton.<String>builder(v -> Component.literal("survival".equals(v) ? "Survival" : "PvP"), s.survival() ? "survival" : "pvp")
                .withValues(List.of("pvp", "survival"))
                .withTooltip(v -> Tooltip.create(Component.literal("survival".equals(v)
                        ? "When you die, and before a villager trade or a workstation (crafting table, furnace, anvil...) opens. At most one of those every " + (MomentTrigger.COOLDOWN_MS / 60_000) + " minutes."
                        : "Only when you die.")))
                .create(x1, y, 150, 20, Component.literal("Mode"), (b, v) -> change(x -> x.mode = v)));
        addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(v + "s"), s.maxHoldSeconds)
                .withValues(withValue(HOLD, s.maxHoldSeconds))
                .withTooltip(v -> Tooltip.create(Component.literal("The timer on each card.")))
                .create(x2, y, 150, 20, Component.literal("Timer"), (b, v) -> change(x -> x.maxHoldSeconds = v)));
        y += 24;
        addRenderableWidget(CycleButton.onOffBuilder(s.answerToRespawn)
                .withTooltip(v -> Tooltip.create(Component.literal("After you die, another card comes up until you get one right. Esc still leaves.")))
                .create(x1, y, 150, 20, Component.literal("Answer to respawn"), (b, v) -> change(x -> x.answerToRespawn = v)));
        addRenderableWidget(CycleButton.onOffBuilder(s.closeOnTeleport)
                .withTooltip(v -> Tooltip.create(Component.literal(
                        "For minigames: when the next round teleports you, the card closes so you can play. Off: the card waits for your answer.")))
                .create(x2, y, 150, 20, Component.literal("Close on teleport"), (b, v) -> change(x -> x.closeOnTeleport = v)));
        y += 30;

        headings.add(new Object[]{"Answering", y});
        y += 12;
        CycleButton<String> answerBy = addRenderableWidget(CycleButton.<String>builder(
                        v -> Component.literal("voice".equals(v) ? "Voice" : "Keys"), WINDOWS && s.voice() ? "voice" : "keys")
                .withValues(List.of("keys", "voice"))
                .withTooltip(v -> Tooltip.create(Component.literal(WINDOWS
                        ? "Voice: say the answer (or its slot number) into your microphone. Keys still work."
                        : "Voice answers need Windows speech recognition.")))
                .create(x1, y, 150, 20, Component.literal("Answer by"), (b, v) -> change(x -> x.answerBy = v)));
        answerBy.active = WINDOWS;
        boolean aiFound = ai != null && ai.found != null;
        CycleButton<String> grading = addRenderableWidget(CycleButton.<String>builder(
                        v -> Component.literal("ai".equals(v) ? "AI" : "Auto"), aiFound && "ai".equals(s.grading) ? "ai" : "auto")
                .withValues(List.of("auto", "ai"))
                .withTooltip(v -> Tooltip.create(Component.literal(aiFound
                        ? "AI: when a typed answer doesn't match, " + ai.found + " checks whether it means the same thing."
                        : ai != null && ai.signIn != null
                        ? "Sign in to Claude (the button below) to let it check typed answers."
                        : "No AI found, so typed answers are checked automatically.")))
                .create(x2, y, 150, 20, Component.literal("Grading"), (b, v) -> change(x -> x.grading = v)));
        grading.active = aiFound;
        y += 24;
        addRenderableWidget(CycleButton.onOffBuilder(s.animation)
                .withTooltip(v -> Tooltip.create(Component.literal("Off: cards appear and go away instantly.")))
                .create(x1, y, 150, 20, Component.literal("Card animation"), (b, v) -> change(x -> x.animation = v)));
        addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(v + "x"), s.hudScale)
                .withValues(withValue(List.of(1, 2, 3, 4), s.hudScale))
                .create(x2, y, 150, 20, Component.literal("Hotbar size"), (b, v) -> change(x -> x.hudScale = v)));
        y += 24;
        addRenderableWidget(CycleButton.onOffBuilder(s.sounds)
                .create(x1, y, 150, 20, Component.literal("Sounds"), (b, v) -> change(x -> x.sounds = v)));
        addRenderableWidget(CycleButton.<Integer>builder(v -> Component.literal(v == 1 ? "Normal" : "Big"), s.bookScale == 1 ? 1 : 0)
                .withValues(List.of(0, 1))
                .withTooltip(v -> Tooltip.create(Component.literal("Big fills the screen, whatever your GUI scale.")))
                .create(x2, y, 150, 20, Component.literal("Book size"), (b, v) -> change(x -> x.bookScale = v)));
        y += 24;
        if (ai != null && ai.found == null && ai.signIn != null) {
            addRenderableWidget(Button.builder(Component.literal("Sign in to Claude for AI grading…"), b -> {
                        RecallClient.link().signIn(ok -> {
                            status = ok ? "Finish signing in in your browser. This updates by itself." : "Couldn't start the sign-in.";
                            signingIn = ok;
                        });
                    })
                    .tooltip(Tooltip.create(Component.literal("Opens a window that signs Claude Code in with your Claude account. You only do this once.")))
                    .bounds(width / 2 - 155, y, 310, 20).build());
            y += 24;
        }
        y += 6;

        addRenderableWidget(Button.builder(Component.literal("Edit cards…"), b -> minecraft.gui.setScreen(new CardListScreen(this)))
                .bounds(x1, y, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Open the book…"), b -> minecraft.gui.setScreen(new RecallBook(this)))
                .bounds(x2, y, 150, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> {
            try {
                Files.createDirectories(RecallClient.link().dataDir());
                Util.getPlatform().openPath(RecallClient.link().dataDir());
            } catch (Exception e) {
                status = "Couldn't open the folder.";
            }
        }).bounds(x1, y, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Start quiz"), b -> RecallClient.link().quiz(cards -> {
            RecallClient.queueQuiz(cards);
            status = cards.isEmpty() ? "No quiz yet: cards need two weeks." : cards.size() + " quiz cards. Close this to start.";
        })).bounds(x2, y, 150, 20).build());

        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 100, height - 27, 200, 20).build());
    }
    @Override
    public void tick() {
        super.tick();
        if (!signingIn || ++pollTicks < 60) return;
        pollTicks = 0;
        RecallClient.link().ai(true, a -> minecraft.execute(() -> {
            if (a == null || a.found == null) return;
            // Signed in: AI grading is what the sign-in was for, so it's switched on.
            signingIn = false;
            ai = a;
            change(x -> x.grading = "ai");
            status = "Signed in. " + a.found + " now checks typed answers.";
            rebuildWidgets();
        }));
    }

    private static List<Integer> withValue(List<Integer> values, int current) {
        if (values.contains(current)) return values;
        var l = new java.util.ArrayList<>(values);
        l.add(current);
        l.sort(Integer::compare);
        return l;
    }

    private void change(Consumer<Protocol.Settings> edit) {
        Protocol.Settings s = RecallClient.copy(RecallClient.link().settings());
        edit.accept(s);
        RecallClient.link().saveSettings(s);
        if (!s.enabled) CardSession.drop();
        RecallClient.link().refill(ServerLink.currentServer());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);
        g.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
        for (Object[] h : headings) {
            int hy = (int) h[1];
            String text = (String) h[0];
            int tw = font.width(text);
            g.text(font, text, width / 2 - tw / 2, hy, 0xFFFFFF55, true);
            g.fill(width / 2 - 155, hy + 4, width / 2 - tw / 2 - 6, hy + 5, 0x60FFFFFF);
            g.fill(width / 2 + tw / 2 + 6, hy + 4, width / 2 + 155, hy + 5, 0x60FFFFFF);
        }
        if (!status.isEmpty()) g.centeredText(font, status, width / 2, height - 42, 0xFFA0A0A0);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
