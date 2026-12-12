package dev.recall.core;

/** FSRS memory state of one card. A card with no state is new. */
public final class CardState {
    public double stability;
    public double difficulty;
    /** Epoch millis of the last review. */
    public long lastReview;
    /** Epoch millis when the card is next due. */
    public long due;
    public int reps;
    public int lapses;
    /** Book tick: set at full hearts, cleared below 8 hearts. */
    public boolean ticked;
    /** Difficulty step (see {@link Ramp}); -1 for cards answered before steps existed. */
    public int step = -1;

    public CardState() {
    }

    public CardState(double stability, double difficulty, long lastReview, long due) {
        this.stability = stability;
        this.difficulty = difficulty;
        this.lastReview = lastReview;
        this.due = due;
    }

    public CardState copy() {
        CardState c = new CardState(stability, difficulty, lastReview, due);
        c.reps = reps;
        c.lapses = lapses;
        c.ticked = ticked;
        c.step = step;
        return c;
    }
}
