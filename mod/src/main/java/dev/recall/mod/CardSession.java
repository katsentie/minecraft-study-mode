package dev.recall.mod;

import dev.recall.core.AutoGrader;
import dev.recall.core.Card;
import dev.recall.core.Protocol;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * One card on screen, from the moment it slides up until it slides away. Lives on the game thread.
 * The HUD draws it and {@link CardScreen} feeds it keys; this class decides what happens.
 */
public final class CardSession {
    public enum Phase { OPENING, ASKING, GRADING, FEEDBACK, CLOSING }

    public static final long SLIDE_MS = 150;
    private static final long RIGHT_MS = 400;
    /** After a miss the right answer stays up until you press a key, but keys only count after this. */
    public static final long ACK_MIN_MS = 1000;
    private static final long SKIP_HOLD_MS = 1000;
    private static final long BLINK_MS = 600;
    /** Longest wait for the AI to check a typed answer (Claude Code takes a few seconds to start). */
    private static final long AI_WAIT_MS = 20_000;

    private static CardSession current;

    public final Protocol.NextCard next;
    public final Card card;
    /** Choice text shown in each hotbar slot, shuffled so the right answer isn't always slot 1. */
    public final List<String> slots;
    public final boolean typed;
    private final long openedAt;
    private final double limitSeconds;

    private Phase phase = Phase.OPENING;
    private long phaseAt;
    private long answerMs;
    private int pickedSlot = -1;
    /** The answer the scroll wheel has selected, or -1 before any scrolling. */
    private int hoverSlot = -1;
    private final StringBuilder text = new StringBuilder();
    private boolean right;
    private boolean skipped;
    private boolean timedOut;
    /** Closed with Esc: no more cards for this death, even with "answer to respawn" on. */
    private boolean escaped;
    /** Let go because the round started again. */
    private boolean released;
    private int halfHearts;
    private int halfFood;
    private long heartsChangedAt = -1;
    private long sneakSince = -1;

    private CardSession(Protocol.NextCard next, long now) {
        this.next = next;
        this.card = next.card;
        this.typed = card.isTyped();
        this.openedAt = now;
        this.phaseAt = now;
        this.halfHearts = next.halfHearts;
        this.halfFood = next.halfFood;
        double limit = next.limitSeconds > 0 ? next.limitSeconds : RecallClient.link().settings().maxHoldSeconds;
        this.limitSeconds = Math.min(limit, RecallClient.link().settings().maxHoldSeconds);
        List<String> s = new ArrayList<>(card.choices());
        Collections.shuffle(s, new Random(now));
        this.slots = typed ? List.of() : List.copyOf(s);
    }

    private static boolean animated() {
        return RecallClient.link().settings().animation;
    }

    public static CardSession current() {
        return current;
    }

    public static boolean active() {
        return current != null;
    }

    /** Put a card up. Does nothing if one is already up. */
    public static void open(Protocol.NextCard next) {
        if (current != null || next == null || next.card == null) return;
        current = new CardSession(next, now());
        if (current.typed) RecallClient.chatGuard().typedCardOpened();
        RecallClient.showCardScreen();
    }

    // ---- what the HUD reads ----

    /** Overall progress, as the hunger bar. */
    public int halfFood() {
        return halfFood;
    }

    public Phase phase() {
        return phase;
    }

    /** 0 at the bottom (normal hotbar), 1 in the middle of the screen. */
    public float slide() {
        long t = now();
        // With the animation off the card is just there, and just gone.
        if (!animated()) return phase == Phase.CLOSING ? 0f : 1f;
        if (phase == Phase.OPENING) return dev.recall.core.HudMath.slide(t - openedAt, SLIDE_MS, true);
        if (phase == Phase.CLOSING) return dev.recall.core.HudMath.slide(t - phaseAt, SLIDE_MS, false);
        return 1f;
    }

    /** XP bar: time left, as a fraction. Frozen once answered. */
    public float timeLeft() {
        long end = phase == Phase.OPENING || phase == Phase.ASKING ? now() : openedAt + answerMs;
        return dev.recall.core.HudMath.timerLeft(end - openedAt, limitSeconds);
    }

    /** XP level while a card is up: whole seconds left. Frozen once answered. */
    public int secondsLeft() {
        return dev.recall.core.HudMath.secondsLeft(timeLeft(), limitSeconds);
    }

    public int halfHearts() {
        return halfHearts;
    }

    public boolean heartsBlinking() {
        return heartsChangedAt >= 0 && now() - heartsChangedAt < BLINK_MS;
    }

    public int pickedSlot() {
        return pickedSlot;
    }

    public int hoverSlot() {
        return hoverSlot;
    }

    public boolean wasTimedOut() {
        return timedOut;
    }

    /** The slot holding the right answer, or -1 for a typed card. */
    public int rightSlot() {
        return typed ? -1 : slots.indexOf(card.rightChoice());
    }

    public String text() {
        return text.toString();
    }

    public boolean answered() {
        return phase == Phase.FEEDBACK || phase == Phase.CLOSING;
    }

    public boolean wasRight() {
        return right;
    }

    public boolean wasSkipped() {
        return skipped;
    }

    /** True while the right answer is up after a miss, waiting for a key. */
    public boolean waitingForAck() {
        return phase == Phase.FEEDBACK && !right && !skipped;
    }

    /** True once a key will close the missed card. */
    public boolean canAck() {
        return waitingForAck() && now() - phaseAt >= ACK_MIN_MS;
    }

    /** Cards from a death (not test, quiz or auto cards). */
    public boolean fromDeath() {
        return next.kind == null || "death".equals(next.kind);
    }

    // ---- leaving ----

    /** Esc: skip the card (nothing is recorded), or close the answer after a miss. */
    public void escape() {
        escaped = true;
        if (phase == Phase.FEEDBACK) setPhase(Phase.CLOSING);
        else skip();
    }

    /** Any key after a miss: you've seen the right answer. */
    public void acknowledge() {
        if (canAck()) setPhase(Phase.CLOSING);
    }

    /** The round started again (minigames): let go in any phase. */
    public void release() {
        released = true;
        if (phase == Phase.FEEDBACK) setPhase(Phase.CLOSING);
        else skip();
    }

    // ---- input from CardScreen ----

    public void pickSlot(int slot) {
        if (phase != Phase.ASKING || typed || slot < 0 || slot >= slots.size()) return;
        pickedSlot = slot;
        finish(slot == rightSlot(), false, slots.get(slot));
    }

    /** Scroll wheel: move the selection like the normal hotbar, wrapping at the ends. */
    public void scroll(int direction) {
        if (phase != Phase.ASKING || typed || slots.isEmpty() || direction == 0) return;
        int n = slots.size();
        if (hoverSlot < 0) hoverSlot = direction > 0 ? 0 : n - 1;
        else hoverSlot = Math.floorMod(hoverSlot + direction, n);
    }

    /** Click or Enter: answer with the scrolled-to slot, if there is one. */
    public void pickHovered() {
        if (hoverSlot >= 0) pickSlot(hoverSlot);
    }

    public void type(String s) {
        if (phase != Phase.ASKING || !typed) return;
        for (int i = 0; i < s.length() && text.length() < Card.TYPED_MAX; i++) {
            char c = s.charAt(i);
            if (c >= ' ' && c != 127) text.append(c);
        }
    }

    /** A typed answer said out loud: it replaces whatever was typed and is checked at once. */
    public void sayTyped(String answer) {
        if (phase != Phase.ASKING || !typed) return;
        text.setLength(0);
        type(answer);
        submitTyped();
    }

    public void backspace(boolean word) {
        if (phase != Phase.ASKING || text.isEmpty()) return;
        if (!word) {
            text.deleteCharAt(text.length() - 1);
            return;
        }
        int i = text.length();
        while (i > 0 && text.charAt(i - 1) == ' ') i--;
        while (i > 0 && text.charAt(i - 1) != ' ') i--;
        text.setLength(i);
    }

    public void submitTyped() {
        if (phase != Phase.ASKING || !typed) return;
        String answer = text.toString().trim();
        if (answer.isEmpty()) return;
        answerMs = now() - openedAt;
        boolean useAi = "ai".equals(RecallClient.link().settings().grading) && RecallClient.link().isUp();
        boolean match = AutoGrader.isRight(answer, card.typed());
        // A match is right at once; the AI is only asked about answers that don't match.
        if (!useAi || match) {
            finish(match, false, answer);
            return;
        }
        phase = Phase.GRADING;
        phaseAt = now();
        // The AI gets the rest of the timer, and at least AI_WAIT_MS; then Auto decides.
        long wait = Math.max(AI_WAIT_MS, (long) (limitSeconds * 1000) - answerMs);
        RecallClient.link().grade(card.id(), answer)
                .completeOnTimeout(null, wait, TimeUnit.MILLISECONDS)
                .thenAccept(res -> Minecraft.getInstance().execute(() -> {
                    if (current != this || phase != Phase.GRADING) return;
                    boolean ok = res != null ? res.right : AutoGrader.isRight(answer, card.typed());
                    finish(ok, false, answer);
                }));
    }

    public void sneak(boolean down) {
        sneakSince = down ? now() : -1;
    }

    /** Close the card without changing its schedule, e.g. when a new round starts. */
    public void skip() {
        if (phase == Phase.OPENING || phase == Phase.ASKING || phase == Phase.GRADING) finish(false, true, null);
    }

    // ---- ticking ----

    /** Called every client tick and every frame; cheap. */
    public void tick() {
        long t = now();
        switch (phase) {
            case OPENING -> {
                if (!animated() || t - openedAt >= SLIDE_MS) setPhase(Phase.ASKING);
            }
            case ASKING -> {
                boolean canSkip = !typed || text.isEmpty();
                if (sneakSince >= 0 && canSkip && t - sneakSince >= SKIP_HOLD_MS) finish(false, true, null);
                else if (timeLeft() <= 0) timeOut();
            }
            case GRADING -> { }
            case FEEDBACK -> {
                // A miss waits for acknowledge(); a right answer goes by itself.
                if ((right || skipped) && t - phaseAt >= RIGHT_MS) setPhase(Phase.CLOSING);
            }
            case CLOSING -> {
                if (!animated() || t - phaseAt >= SLIDE_MS) end();
            }
        }
    }

    /**
     * Time's up. Whatever is typed so far gets graded; otherwise it counts as a miss, so the card
     * shows the right answer and comes back sooner, the same as a wrong pick.
     */
    private void timeOut() {
        timedOut = true;
        if (typed && !text.toString().isBlank()) {
            submitTyped();
            if (phase == Phase.ASKING) finish(false, false, null);
            return;
        }
        finish(false, false, null);
    }

    private void finish(boolean isRight, boolean isSkip, String picked) {
        if (answerMs == 0) answerMs = now() - openedAt;
        right = isRight;
        skipped = isSkip;
        setPhase(skipped ? Phase.CLOSING : Phase.FEEDBACK);
        if (!skipped) sound(right ? SoundEvents.EXPERIENCE_ORB_PICKUP : SoundEvents.PLAYER_HURT, right ? 1.0f : 1.0f);
        if (typed) RecallClient.chatGuard().typedCardClosed(text.toString(), System.currentTimeMillis());

        if ("debug".equals(next.kind)) {
            // Test cards never reach the study data.
            if (!skipped) bumpHearts(right ? Math.min(20, halfHearts + 2) : Math.max(0, halfHearts - 2));
            return;
        }
        Protocol.Result r = new Protocol.Result();
        r.cardId = card.id();
        r.time = System.currentTimeMillis();
        r.pauseSeconds = DeathTrigger.pauseSoFar();
        r.answerSeconds = answerMs / 1000.0;
        r.picked = typed ? null : picked;
        r.right = right;
        r.skipped = skipped;
        r.session = RecallClient.session();
        r.kind = next.kind == null ? "death" : next.kind;
        r.step = next.step;
        RecallClient.link().sendResult(r, res -> {
            if (current == this && !skipped) {
                bumpHearts(res.halfHearts);
                if (res.halfFood >= 0) halfFood = res.halfFood;
            }
            RecallClient.link().refreshBook(b -> {});
        });
        if (fromDeath()) DeathTrigger.cardShown();
    }

    private void bumpHearts(int value) {
        if (value != halfHearts) heartsChangedAt = now();
        halfHearts = value;
    }

    private void setPhase(Phase p) {
        phase = p;
        phaseAt = now();
    }

    private void end() {
        current = null;
        // "Answer to respawn": a miss (or a timeout) brings the next card, until one is right.
        boolean again = fromDeath() && !right && !escaped && !released
                && RecallClient.link().settings().answerToRespawn;
        if (again && DeathTrigger.nextInChain()) return;
        RecallClient.closeCardScreen();
        RecallClient.link().refill(ServerLink.currentServer());
    }

    /** Leave the world or turn Recall off: drop the card without logging anything. */
    public static void drop() {
        if (current == null) return;
        if (current.typed) RecallClient.chatGuard().typedCardClosed(current.text.toString(), System.currentTimeMillis());
        current = null;
        RecallClient.closeCardScreen();
    }

    private static void sound(SoundEvent e, float pitch) {
        if (!RecallClient.link().settings().sounds) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(e), pitch, 0.6f));
    }

    static long now() {
        return System.nanoTime() / 1_000_000L;
    }
}
