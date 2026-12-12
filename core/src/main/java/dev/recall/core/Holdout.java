package dev.recall.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Proof it works: 1 in 5 new cards is held back from in-game review. After 2 to 4 weeks a short
 * quiz asks cards from both groups, so you can see whether in-game review helped.
 */
public final class Holdout {
    public static final long MIN_AGE_MS = 14 * Fsrs.DAY_MS;
    public static final long MAX_AGE_MS = 28 * Fsrs.DAY_MS;

    private Holdout() {
    }

    /** Stable 1-in-5 split by card id. */
    public static boolean heldOut(String cardId) {
        return Math.floorMod(stableHash(cardId), 5) == 0;
    }

    static int stableHash(String s) {
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x01000193;
        }
        return h;
    }

    public record Quiz(List<Card> heldOut, List<Card> reviewed) {
        public boolean isEmpty() {
            return heldOut.isEmpty() || reviewed.isEmpty();
        }
    }

    /**
     * Builds the quiz from cards added 2 to 4 weeks ago that weren't quizzed yet: up to
     * {@code perGroup} held-back cards and as many reviewed cards.
     */
    public static Quiz quiz(List<Card> cards, Map<String, Long> addedAt, java.util.Set<String> quizzed,
                            long now, int perGroup, long seed) {
        List<Card> held = new ArrayList<>();
        List<Card> rev = new ArrayList<>();
        for (Card c : cards) {
            Long added = addedAt.get(c.id());
            if (added == null || quizzed.contains(c.id())) continue;
            long age = now - added;
            if (age < MIN_AGE_MS || age > MAX_AGE_MS) continue;
            (heldOut(c.id()) ? held : rev).add(c);
        }
        Random r = new Random(seed);
        Collections.shuffle(held, r);
        Collections.shuffle(rev, r);
        int n = Math.min(perGroup, Math.min(held.size(), rev.size()));
        return new Quiz(new ArrayList<>(held.subList(0, n)), new ArrayList<>(rev.subList(0, n)));
    }
}
