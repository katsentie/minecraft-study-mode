package dev.recall.core;

/** FSRS ratings. Recall only uses Again (wrong), Hard (right but slow) and Good (right). */
public enum Rating {
    AGAIN(1), HARD(2), GOOD(3), EASY(4);

    public final int value;

    Rating(int value) {
        this.value = value;
    }
}
