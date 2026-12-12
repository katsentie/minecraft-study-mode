package dev.recall.core;

/**
 * Hunger shows your progress on everything you're studying, 0 to 20 half drumsticks. Each card
 * counts half for how far it has stepped up (pick from 2, pick from all, type it) and half for its
 * hearts, so the bar fills as the whole set moves from new to known.
 */
public final class Hunger {
    private Hunger() {
    }

    /** One card's progress, 0 to 1. A card never answered has none. */
    public static double cardProgress(Card c, CardState s) {
        if (s == null) return 0;
        double hearts = Hearts.halfHearts(s) / (double) Hearts.FULL;
        int last = Ramp.lastStep(c);
        double steps = last == 0 ? hearts : Ramp.step(c, s) / (double) last;
        return (hearts + steps) / 2;
    }

    /** Average progress as half drumsticks. Empty set: full. */
    public static int halfFood(double totalProgress, int cards) {
        if (cards <= 0) return 20;
        return (int) Math.round(20.0 * totalProgress / cards);
    }
}