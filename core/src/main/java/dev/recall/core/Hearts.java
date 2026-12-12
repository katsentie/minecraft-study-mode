package dev.recall.core;

/** Hearts show how well a card is known: 10 x min(1, stability / 21 days), in half hearts. */
public final class Hearts {
    public static final double FULL_DAYS = 21.0;
    public static final int FULL = 20;
    /** Ticks come off below 8 hearts. */
    public static final int UNTICK_BELOW = 16;

    private Hearts() {
    }

    /** 0 to 20 half hearts. New cards have 0. */
    public static int halfHearts(CardState s) {
        if (s == null) return 0;
        return (int) Math.round(FULL * Math.min(1.0, s.stability / FULL_DAYS));
    }

    /** A tick goes on at full hearts and comes off below 8 hearts. In between it stays as it was. */
    public static boolean ticked(boolean before, int halfHearts) {
        if (halfHearts >= FULL) return true;
        if (halfHearts < UNTICK_BELOW) return false;
        return before;
    }
}
