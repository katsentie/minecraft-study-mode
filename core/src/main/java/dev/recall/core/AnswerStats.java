package dev.recall.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Running medians for how long answers take (choice and typed apart) and how long the respawn
 * pause is on each server. A card is shown only if its usual answer time x 1.5 fits the pause.
 */
public final class AnswerStats {
    public static final double MARGIN = 1.5;

    public Median choiceSeconds = new Median(3.0);
    public Median typedSeconds = new Median(8.0);
    public Map<String, Median> pauseSeconds = new HashMap<>();
    public double defaultPause = 8.0;

    public double answerSeconds(Card card) {
        return (card.isTyped() ? typedSeconds : choiceSeconds).get();
    }

    public boolean fits(Card card, double availableSeconds) {
        return answerSeconds(card) * MARGIN <= availableSeconds;
    }

    public void recordAnswer(Card card, double seconds) {
        (card.isTyped() ? typedSeconds : choiceSeconds).add(seconds);
    }

    public double pause(String server) {
        Median m = pauseSeconds.get(key(server));
        return m == null ? defaultPause : m.get();
    }

    public void recordPause(String server, double seconds) {
        pauseSeconds.computeIfAbsent(key(server), k -> new Median(defaultPause)).add(seconds);
    }

    private static String key(String server) {
        return server == null || server.isBlank() ? "singleplayer" : server;
    }

    /** Wrong and quick: faster than 3/4 of the usual answer time for that kind of card. */
    public boolean confidentMistake(Card card, double seconds) {
        return seconds < answerSeconds(card) * 0.75;
    }

    /** Right answers slower than twice the usual time count as Hard. */
    public Rating ratingFor(Card card, boolean right, double seconds) {
        if (!right) return Rating.AGAIN;
        return seconds > answerSeconds(card) * 2 ? Rating.HARD : Rating.GOOD;
    }
}
