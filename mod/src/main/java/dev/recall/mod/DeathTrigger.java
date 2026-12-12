package dev.recall.mod;

import dev.recall.core.Protocol;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * Notices deaths, puts a card up, and measures the respawn pause: the time from dying until the
 * next round starts (you leave spectator, or get teleported far), capped at the max hold setting.
 *
 * <p>Deaths are caught three ways: the server's kill packet (also covers instant respawn, where no
 * death screen shows), health reaching 0, and on servers that fake deaths, a "you died" title or
 * being switched to spectator. The card replaces the death screen; you respawn when it closes.
 */
public final class DeathTrigger {
    /** Two death signals this close together are the same death. */
    private static final long DEDUPE_MS = 1500;
    /** A card fetched after the death still shows if it arrives within this. */
    private static final long LATE_CARD_MS = 5000;
    /** Teleports right after a death are the respawn itself, not a new round. */
    private static final long RESTART_GRACE_MS = 1500;
    private static final double TELEPORT_BLOCKS = 16;
    private static final Pattern DIED_TITLE = Pattern.compile(
            "you died|you have died|you were killed|you got killed|you are dead|eliminated|game over|wasted");

    private static boolean wasDead;
    private static long lastDeathAt = -DEDUPE_MS;
    /** When the current pause started, or -1 when no pause is being measured. */
    private static long deathAt = -1;
    private static boolean cardShown;
    private static Protocol.NextCard waiting;
    /** A card fetch for this death is in flight. */
    private static boolean fetching;
    /** The next card of an "answer to respawn" chain is in flight. */
    private static boolean chainFetching;

    private static LocalPlayer lastPlayer;
    private static Vec3 lastPos;
    private static boolean wasSpectator;

    private DeathTrigger() {
    }

    /** From the combat-kill packet, the health check and the title check; the first one wins. */
    public static void onDeath() {
        long now = CardSession.now();
        if (now - lastDeathAt < DEDUPE_MS) return;
        lastDeathAt = now;
        if (deathAt >= 0) endPause(maxHoldSeconds());
        deathAt = now;
        cardShown = false;
        waiting = null;
        if (!RecallClient.link().settings().enabled || CardSession.active()) return;
        Optional<Protocol.NextCard> next = RecallClient.link().take();
        if (next.isPresent()) {
            waiting = next.get();
            return;
        }
        // Died again before the ready list refilled (or nothing fit): ask for one now.
        long thisDeath = deathAt;
        fetching = true;
        RecallClient.link().fetchOne(ServerLink.currentServer(), n -> {
            fetching = false;
            if (n == null || deathAt != thisDeath || CardSession.active()) return;
            if (CardSession.now() - thisDeath <= LATE_CARD_MS) waiting = n;
        });
    }

    /** Titles from the server. Some minigames never kill you; they show "You died!" instead. */
    public static void onTitle(Component title) {
        if (title == null || ServerLink.currentServer().isEmpty()) return;
        String text = title.getString().toLowerCase(Locale.ROOT);
        if (DIED_TITLE.matcher(text).find()) onDeath();
    }

    /**
     * "Answer to respawn": the card was missed, so the next one comes up. Returns false if there
     * is no next card at all, so the caller closes the card screen.
     */
    static boolean nextInChain() {
        if (!RecallClient.link().settings().enabled) return false;
        Optional<Protocol.NextCard> next = RecallClient.link().take();
        if (next.isPresent()) {
            CardSession.open(next.get());
            return true;
        }
        if (!RecallClient.link().isUp()) return false;
        chainFetching = true;
        RecallClient.holdCardScreen();
        RecallClient.link().fetchOne(ServerLink.currentServer(), n -> {
            chainFetching = false;
            if (n != null && !CardSession.active() && Minecraft.getInstance().gui.screen() instanceof CardScreen) {
                CardSession.open(n);
            } else if (!CardSession.active()) {
                RecallClient.closeCardScreen();
            }
            RecallClient.link().refill(ServerLink.currentServer());
        });
        return true;
    }

    static boolean chainWaiting() {
        return chainFetching;
    }

    /** Seconds since the death, capped at max hold. 0 when no death is being timed (a test card). */
    public static double pauseSoFar() {
        if (deathAt < 0) return 0;
        return Math.min(maxHoldSeconds(), (CardSession.now() - deathAt) / 1000.0);
    }

    public static void cardShown() {
        cardShown = true;
    }

    static void tick(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            CardSession.drop();
            waiting = null;
            deathAt = -1;
            lastPlayer = null;
            return;
        }

        boolean dead = player.isDeadOrDying();
        if (dead && !wasDead) onDeath();
        wasDead = dead;

        // Servers that fake deaths often switch you to spectator instead.
        boolean spectator = mc.gameMode != null && mc.gameMode.isSpectator();
        if (spectator && !wasSpectator && player == lastPlayer && !dead && !ServerLink.currentServer().isEmpty()) onDeath();

        // Put the card up once nothing else is on screen. It replaces the death screen; closing
        // the card respawns you (see CardScreen). The loading screen after a respawn replaces any
        // screen, so a card that was up comes back here too.
        boolean free = mc.gui.screen() == null || mc.gui.screen() instanceof DeathScreen;
        if (free && waiting != null) {
            Protocol.NextCard n = waiting;
            waiting = null;
            CardSession.open(n);
        } else if (free && CardSession.active() && !(mc.gui.screen() instanceof CardScreen)) {
            RecallClient.showCardScreen();
        }

        watchForRestart(mc, player, spectator);
    }

    private static void watchForRestart(Minecraft mc, LocalPlayer player, boolean spectator) {
        Vec3 pos = player.position();
        boolean samePlayer = player == lastPlayer;
        boolean restarted = false;
        long sinceDeath = deathAt < 0 ? 0 : CardSession.now() - deathAt;
        if (deathAt >= 0 && samePlayer && !player.isDeadOrDying() && sinceDeath > RESTART_GRACE_MS) {
            if (wasSpectator && !spectator) restarted = true;
            else if (lastPos != null && pos.distanceTo(lastPos) > TELEPORT_BLOCKS) restarted = true;
        }
        // A new player entity (a respawn) resets the baseline instead of counting as a teleport.
        lastPlayer = player;
        lastPos = pos;
        wasSpectator = spectator;

        if (deathAt < 0) return;
        double seconds = sinceDeath / 1000.0;
        if (restarted) {
            endPause(Math.min(seconds, maxHoldSeconds()));
            // The round started. Only let go if you asked for that; otherwise a teleport (a
            // respawn point, /home, a portal) would close the card before you could answer.
            Protocol.Settings set = RecallClient.link().settings();
            if (set.closeOnTeleport && !set.answerToRespawn) {
                CardSession s = CardSession.current();
                if (s != null && s.fromDeath()) s.release();
                waiting = null;
            }
        } else if (seconds >= maxHoldSeconds()) {
            // A plain survival respawn never "restarts", so it counts as the longest pause.
            endPause(maxHoldSeconds());
        }
    }

    private static void endPause(double seconds) {
        Protocol.Death d = new Protocol.Death();
        d.session = RecallClient.session();
        d.time = System.currentTimeMillis();
        d.server = ServerLink.currentServer();
        d.pauseSeconds = seconds;
        d.cardShown = cardShown;
        RecallClient.link().sendDeath(d);
        deathAt = -1;
    }

    private static double maxHoldSeconds() {
        return RecallClient.link().settings().maxHoldSeconds;
    }
}
