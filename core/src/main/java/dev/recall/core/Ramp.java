package dev.recall.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Cards get harder as you learn them. Each card has steps:
 * <ol>
 *   <li>pick from 2 answers,</li>
 *   <li>pick from all its answers (4 at most),</li>
 *   <li>for typed cards only: type the answer.</li>
 * </ol>
 * A right answer moves the card up one step, a wrong one moves it back one. Typed cards borrow
 * wrong answers from other cards in the same topic (then subject) for their choice steps.
 */
public final class Ramp {
    /** Longest answer that still gets 4 choices; longer ones get 3 so they fit the hotbar. */
    static final int FOUR_CHOICE_MAX = 16;
    /** Longest borrowed wrong answer. */
    static final int BORROW_MAX = 40;

    private Ramp() {
    }

    /** Index of the last (hardest) step for this card: 0, 1 or 2. */
    public static int lastStep(Card c) {
        if (c.isTyped()) return 2;
        return c.choices().size() > 2 ? 1 : 0;
    }

    /** The step a card is on now. Cards answered before steps existed start where their hearts say. */
    public static int step(Card c, CardState s) {
        int last = lastStep(c);
        if (s == null) return 0;
        if (s.step < 0) {
            int hh = Hearts.halfHearts(s);
            return Math.min(last, hh >= 8 ? 2 : hh >= 3 ? 1 : 0);
        }
        return Math.min(last, s.step);
    }

    /** The step after an answer given at {@code shown}. */
    public static int after(Card c, int shown, boolean right) {
        return right ? Math.min(lastStep(c), shown + 1) : Math.max(0, shown - 1);
    }

    /** Easier steps can't earn a full rating: recognising an answer isn't the same as recalling it. */
    public static Rating cap(Card c, int shown, Rating r) {
        if (r == Rating.AGAIN || shown >= lastStep(c)) return r;
        if (shown == 0) return Rating.HARD;
        return r.value > Rating.GOOD.value ? Rating.GOOD : r;
    }

    /**
     * The card as it should be asked at this step: a choice card with fewer answers, a typed card
     * turned into a choice card, or the card itself at its last step. Same id, so answers count
     * for the real card. {@code all} is every card, for borrowing wrong answers.
     */
    public static Card present(Card c, int step, List<Card> all, Random rnd) {
        if (step >= lastStep(c)) return c;
        if (!c.isTyped()) {
            // Fewer choices: the right one and one wrong one.
            List<String> wrong = new ArrayList<>(c.choices());
            String right = c.rightChoice();
            wrong.remove(c.answer());
            String w = wrong.get(rnd.nextInt(wrong.size()));
            return withChoices(c, List.of(right, w));
        }
        String right = capitalize(c.shownAnswer());
        int want = step == 0 ? 1 : (right.length() <= FOUR_CHOICE_MAX ? 3 : 2);
        List<String> wrong = borrow(c, all, want, rnd);
        // Nothing to borrow (a one-card subject): it can only be typed.
        if (wrong.isEmpty()) return c;
        List<String> choices = new ArrayList<>();
        choices.add(right);
        choices.addAll(wrong);
        return withChoices(c, choices);
    }

    private static Card withChoices(Card c, List<String> choices) {
        return new Card(c.id(), c.subject(), c.topic(), c.prompt(), choices, 0, null, c.approved(), c.image(), c.note());
    }

    /**
     * Wrong answers from other cards: other typed answers first (terms look like terms), then
     * the same topic, then similar length.
     */
    static List<String> borrow(Card c, List<Card> all, int count, Random rnd) {
        Set<String> rightForms = new HashSet<>();
        for (String t : c.typed()) rightForms.add(AutoGrader.normalize(t));
        String right = c.shownAnswer();
        List<Card> pool = new ArrayList<>(all);
        java.util.Collections.shuffle(pool, rnd);
        pool.sort(Comparator.comparingInt((Card o) -> o.isTyped() == c.isTyped() ? 0 : 1)
                .thenComparingInt(o -> o.topic().equals(c.topic()) ? 0 : 1)
                .thenComparingInt(o -> Math.abs(o.shownAnswer().length() - right.length()) / 8));
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>(rightForms);
        for (Card o : pool) {
            if (out.size() >= count) break;
            if (o.id().equals(c.id()) || !o.subject().equals(c.subject()) || !o.approved()) continue;
            String a = o.shownAnswer();
            if (a == null || a.isBlank() || a.length() > BORROW_MAX) continue;
            String n = AutoGrader.normalize(a);
            // Never offer something that would be graded right, or the same answer twice.
            if (n.isEmpty() || !seen.add(n) || AutoGrader.isRight(a, c.typed())) continue;
            out.add(capitalize(a));
        }
        return out;
    }

    static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    /**
     * The card to time an answer by: a typed card asked as choices is answered about as fast as a
     * choice card, so it's timed like one.
     */
    public static Card timedAs(Card c, int step) {
        if (!c.isTyped() || step >= lastStep(c)) return c;
        return Card.choice(c.id(), c.subject(), c.topic(), c.prompt(), List.of("a", "b"), 0);
    }

    /** "Step 2 of 3", for the card and the book. */
    public static String label(int step, int last) {
        return "Step " + (step + 1) + " of " + (last + 1);
    }
}
