package dev.recall.core;

/**
 * One review log entry. {@code picked} is the choice text for choice cards and null for typed
 * cards (typed text is never stored). {@code kind} is "death", "debug" or "quiz".
 */
public record ReviewEntry(
        String cardId,
        long time,
        double pauseSeconds,
        double answerSeconds,
        String picked,
        boolean right,
        boolean skipped,
        String session,
        String kind) {
}
