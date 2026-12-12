package dev.recall.core;

/** Layout math for the card HUD, kept here so it can be tested without Minecraft. */
public final class HudMath {
    public static final int HOTBAR_WIDTH = 182;

    private HudMath() {
    }

    /** The HUD scale to use: the chosen one (2 or 3) unless the hotbar would be wider than 90% of the screen. */
    public static int scale(int chosen, int guiWidth) {
        for (int s = chosen; s >= 1; s--) {
            if (HOTBAR_WIDTH * s <= guiWidth * 0.9 || s == 1) return s;
        }
        return 1;
    }

    /** Height of the hearts, XP bar and hotbar together, in unscaled pixels. */
    public static final int BLOCK_HEIGHT = 39;

    /** Like {@link #scale(int, int)}, and the block below the screen's middle must also fit the screen's height. */
    public static int scale(int chosen, int guiWidth, int guiHeight) {
        for (int s = scale(chosen, guiWidth); s >= 1; s--) {
            if (guiHeight / 2 + 10 + BLOCK_HEIGHT * s <= guiHeight - 2 || s == 1) return s;
        }
        return 1;
    }

    public enum TitleSize { TITLE, SUBTITLE, SMALL }

    /** The question never uses more than this much of the screen width, so it keeps a margin. */
    public static final double QUESTION_WIDTH = 0.8;

    /**
     * Title size (4x) if the question fits on one line, else subtitle size (2x) if it fits in two
     * lines, else 1x. Widths are in unscaled font pixels.
     */
    public static TitleSize titleSize(int textWidth, int guiWidth) {
        if (textWidth * 4 <= guiWidth * QUESTION_WIDTH) return TitleSize.TITLE;
        if (textWidth * 2 <= guiWidth * QUESTION_WIDTH * 2) return TitleSize.SUBTITLE;
        return TitleSize.SMALL;
    }

    /** Answer text scale in a slot: HUD scale if it fits the 16px slot at that scale, else 1x. */
    public static float slotTextScale(int textWidth, int hudScale) {
        return textWidth <= 18 ? hudScale : 1f;
    }

    /** Width of one hotbar slot in the vanilla sprite, divider included. */
    public static final int SLOT_PITCH = 20;
    /** Room for text inside a run of slots: the inner area, less the frame on each side. */
    public static int slotRoom(int span) {
        return SLOT_PITCH * span - 4;
    }

    /**
     * Real screen pixels per hotbar-sprite pixel while a card is up: one step bigger than the
     * chosen HUD scale, kept a whole number so the sprites stay crisp, and shrunk until the block
     * fits the window. Never smaller than the normal HUD ({@code guiScale}).
     */
    public static int pixelSize(int hudScale, int guiScale, int screenWidth, int screenHeight) {
        int p = (int) Math.ceil(guiScale * hudScale * 1.25);
        for (; p > guiScale; p--) {
            boolean fitsWidth = HOTBAR_WIDTH * p <= screenWidth * 0.9;
            boolean fitsHeight = screenHeight / 2 + 10 * guiScale + BLOCK_HEIGHT * p <= screenHeight - 2 * guiScale;
            if (fitsWidth && fitsHeight) return p;
        }
        return guiScale;
    }

    /**
     * How many hotbar slots each answer takes. The 9 slots are shared out evenly (4 answers get 2
     * each), and any left over go to answers whose text doesn't fit their slots, longest first.
     * Slots nobody needs are left off, so the bar can be narrower than the vanilla one.
     *
     * @param textWidths each answer's width in font pixels at sprite scale
     */
    public static int[] slotSpans(int[] textWidths, int slots) {
        int n = Math.min(textWidths.length, slots);
        int[] spans = new int[n];
        if (n == 0) return spans;
        java.util.Arrays.fill(spans, slots / n);
        int extra = slots - (slots / n) * n;
        while (extra > 0) {
            int best = -1;
            double worst = 1.0;
            for (int i = 0; i < n; i++) {
                double over = textWidths[i] / (double) slotRoom(spans[i]);
                if (over > worst) {
                    worst = over;
                    best = i;
                }
            }
            if (best < 0) break;
            spans[best]++;
            extra--;
        }
        return spans;
    }

    /** Whole seconds left on the timer, rounded up, as the XP level shows them. */
    public static int secondsLeft(float fractionLeft, double limitSeconds) {
        if (fractionLeft <= 0 || limitSeconds <= 0) return 0;
        return (int) Math.ceil(fractionLeft * limitSeconds - 1e-6);
    }

    /** Eases the slide: 0 at the bottom, 1 in the middle. */
    public static float slide(long sinceMs, long durationMs, boolean opening) {
        float t = Math.min(1f, Math.max(0f, sinceMs / (float) durationMs));
        float eased = 1f - (1f - t) * (1f - t);
        return opening ? eased : 1f - eased;
    }

    /** XP bar timer: fraction of time left. */
    public static float timerLeft(long elapsedMs, double limitSeconds) {
        if (limitSeconds <= 0) return 0f;
        return (float) Math.max(0, 1 - elapsedMs / (limitSeconds * 1000));
    }
}
