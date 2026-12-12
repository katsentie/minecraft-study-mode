package dev.recall.core;

/**
 * FSRS-6 scheduler, ported from py-fsrs 6.3.4 with no learning or relearning steps and no fuzzing.
 * FsrsTest checks it against values printed by tools/fsrs_reference.py.
 */
public final class Fsrs {
    public static final double[] DEFAULT_PARAMETERS = {
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666,
            0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542};
    public static final double STABILITY_MIN = 0.001;
    public static final long DAY_MS = 86_400_000L;

    private final double[] w;
    private final double retention;
    private final int maxInterval;
    private final double decay;
    private final double factor;

    public Fsrs() {
        this(DEFAULT_PARAMETERS, 0.9, 36500);
    }

    public Fsrs(double[] parameters, double retention, int maxInterval) {
        this.w = parameters.clone();
        this.retention = retention;
        this.maxInterval = maxInterval;
        this.decay = -w[20];
        this.factor = Math.pow(0.9, 1 / decay) - 1;
    }

    /** Whole days between two times, like Python's timedelta.days. */
    static long days(long from, long to) {
        return Math.floorDiv(to - from, DAY_MS);
    }

    /** Chance of remembering the card right now. New cards return 0. */
    public double retrievability(CardState s, long now) {
        if (s == null) return 0;
        long elapsed = Math.max(0, days(s.lastReview, now));
        return Math.pow(1 + factor * elapsed / s.stability, decay);
    }

    /** Returns the new state after one review. {@code s} may be null for a new card. */
    public CardState review(CardState s, Rating rating, long now) {
        CardState n;
        if (s == null) {
            n = new CardState();
            n.stability = initialStability(rating);
            n.difficulty = clampDifficulty(initialDifficulty(rating));
        } else {
            n = s.copy();
            long elapsed = days(s.lastReview, now);
            if (elapsed < 1) {
                n.stability = shortTermStability(s.stability, rating);
            } else {
                n.stability = nextStability(s.difficulty, s.stability, retrievability(s, now), rating);
            }
            n.difficulty = nextDifficulty(s.difficulty, rating);
        }
        n.reps++;
        if (rating == Rating.AGAIN && s != null) n.lapses++;
        n.lastReview = now;
        n.due = now + nextInterval(n.stability) * DAY_MS;
        return n;
    }

    public int nextInterval(double stability) {
        double ivl = stability / factor * (Math.pow(retention, 1 / decay) - 1);
        long rounded = (long) Math.rint(ivl); // Python round(): half to even
        return (int) Math.min(Math.max(rounded, 1), maxInterval);
    }

    double initialStability(Rating r) {
        return Math.max(w[r.value - 1], STABILITY_MIN);
    }

    double initialDifficulty(Rating r) {
        return w[4] - Math.exp(w[5] * (r.value - 1)) + 1;
    }

    static double clampDifficulty(double d) {
        return Math.min(Math.max(d, 1.0), 10.0);
    }

    double shortTermStability(double s, Rating r) {
        double inc = Math.exp(w[17] * (r.value - 3 + w[18])) * Math.pow(s, -w[19]);
        if (r != Rating.AGAIN) inc = Math.max(inc, 1.0);
        return Math.max(s * inc, STABILITY_MIN);
    }

    double nextDifficulty(double d, Rating r) {
        double target = initialDifficulty(Rating.EASY);
        double delta = -(w[6] * (r.value - 3));
        double damped = d + (10.0 - d) * delta / 9.0;
        return clampDifficulty(w[7] * target + (1 - w[7]) * damped);
    }

    double nextStability(double d, double s, double r, Rating rating) {
        double next;
        if (rating == Rating.AGAIN) {
            double longTerm = w[11] * Math.pow(d, -w[12]) * (Math.pow(s + 1, w[13]) - 1) * Math.exp((1 - r) * w[14]);
            double shortTerm = s / Math.exp(w[17] * w[18]);
            next = Math.min(longTerm, shortTerm);
        } else {
            double hard = rating == Rating.HARD ? w[15] : 1;
            double easy = rating == Rating.EASY ? w[16] : 1;
            next = s * (1 + Math.exp(w[8]) * (11 - d) * Math.pow(s, -w[9]) * (Math.exp((1 - r) * w[10]) - 1) * hard * easy);
        }
        return Math.max(next, STABILITY_MIN);
    }
}
