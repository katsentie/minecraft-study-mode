package dev.recall.mod;

import com.mojang.blaze3d.platform.InputConstants;
import dev.recall.core.ChatGuard;
import dev.recall.core.Protocol;
import dev.recall.core.Card;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Recall: a study card each time you die. Client only. */
public final class RecallClient implements ClientModInitializer {
    public static final String ID = "recall";

    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
    private static KeyMapping bookKey;
    private static KeyMapping toggleKey;

    private static ServerLink link;
    private static final ChatGuard CHAT_GUARD = new ChatGuard();
    private static String session = UUID.randomUUID().toString();
    private static boolean inWorld;
    private static int pollTicks;
    private static final Deque<Protocol.NextCard> QUIZ = new ArrayDeque<>();

    @Override
    public void onInitializeClient() {
        link = new ServerLink(FabricLoader.getInstance().getConfigDir().resolve(ID));
        link.start();

        bookKey = register("book", InputConstants.KEY_B);
        // The off switch has no key until you pick one, so it can't be hit by accident.
        toggleKey = register("toggle", InputConstants.UNKNOWN.getValue());

        CardHud.register();
        StudyCommand.register();
        ClientTickEvents.END_CLIENT_TICK.register(RecallClient::tick);
    }

    private static KeyMapping register(String name, int key) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key." + ID + "." + name, InputConstants.Type.KEYBOARD, key, CATEGORY));
    }

    private static void tick(Minecraft mc) {
        boolean nowInWorld = mc.level != null && mc.player != null;
        if (nowInWorld && !inWorld) {
            // A new game session: new subject mixing and relearn queue, fresh cards for this server.
            session = UUID.randomUUID().toString();
            link.refill(ServerLink.currentServer());
        }
        inWorld = nowInWorld;

        DeathTrigger.tick(mc);
        MomentTrigger.tick(mc);
        StudyCommand.tick(mc);
        // Live editing: notice changed deck files and cards edited elsewhere.
        if (++pollTicks >= 40) {
            pollTicks = 0;
            link.pollRevision();
        }
        CardSession s = CardSession.current();
        if (s != null) s.tick();
        Voice.tick(mc);

        // Quiz cards come one after another once the book is closed.
        if (!QUIZ.isEmpty() && mc.gui.screen() == null && !CardSession.active() && mc.player != null
                && !mc.player.isDeadOrDying()) {
            CardSession.open(QUIZ.pollFirst());
        }

        while (bookKey.consumeClick()) {
            if (mc.gui.screen() == null && !CardSession.active()) mc.gui.setScreen(new RecallBook(null));
        }
        while (toggleKey.consumeClick()) {
            Protocol.Settings set = copy(link.settings());
            set.enabled = !set.enabled;
            link.saveSettings(set);
            if (!set.enabled) CardSession.drop();
            mc.gui.hud.setOverlayMessage(Component.literal(set.enabled ? "Study Mode on" : "Study Mode off"), false);
        }
    }

    public static Protocol.Settings copy(Protocol.Settings s) {
        return ServerLink.copy(s);
    }

    /** The holdout quiz: answers are logged but don't change any card's schedule. */
    static void queueQuiz(List<Card> cards) {
        QUIZ.clear();
        for (Card c : cards) {
            Protocol.NextCard n = new Protocol.NextCard();
            n.card = c;
            n.kind = "quiz";
            var book = link.lastBook();
            n.level = book == null ? 0 : book.level;
            n.halfFood = book == null ? 20 : book.halfFood;
            n.answerSeconds = c.isTyped() ? 8 : 3;
            QUIZ.add(n);
        }
    }

    public static ServerLink link() {
        return link;
    }

    public static ChatGuard chatGuard() {
        return CHAT_GUARD;
    }

    public static String session() {
        return session;
    }

    static void showCardScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof CardScreen)) mc.gui.setScreen(new CardScreen());
    }

    /** The card is done. If you're still dead the card screen respawns you before it goes. */
    static void closeCardScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof CardScreen cs) {
            if (mc.player == null) mc.gui.setScreen(null);
            else cs.finish();
        }
    }

    /** Keep the card screen up with no card while the next card of a chain is on its way. */
    static void holdCardScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof CardScreen cs) cs.hold();
    }
}
