package dev.recall.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Picks the next card. Only cards whose usual answer time x 1.5 fits the pause are considered.
 * Due cards come first, the most likely to be forgotten first. Subjects are mixed. If nothing is
 * due, the card with the fewest hearts is reviewed early. Session relearns (confident mistakes)
 * count as due.
 */
public final class Selector {
    private final Fsrs fsrs;

    public Selector(Fsrs fsrs) {
        this.fsrs = fsrs;
    }

    public Optional<Card> pick(List<Card> cards, Map<String, CardState> states, AnswerStats stats,
                               double availableSeconds, long now, String lastSubject,
                               Set<String> relearnNow, Set<String> excluded) {
        List<Card> fitting = new ArrayList<>();
        for (Card c : cards) {
            if (!c.approved()) continue;
            if (excluded != null && excluded.contains(c.id())) continue;
            if (stats.fits(Ramp.timedAs(c, Ramp.step(c, states.get(c.id()))), availableSeconds)) fitting.add(c);
        }
        if (fitting.isEmpty()) return Optional.empty();

        List<Card> due = new ArrayList<>();
        for (Card c : fitting) {
            CardState s = states.get(c.id());
            boolean relearn = relearnNow != null && relearnNow.contains(c.id());
            if (relearn || (s != null && s.due <= now)) due.add(c);
        }

        Comparator<Card> byForgetting = Comparator
                .comparingDouble((Card c) -> relearnNow != null && relearnNow.contains(c.id()) ? -1.0
                        : fsrs.retrievability(states.get(c.id()), now))
                .thenComparing(Card::id);
        Comparator<Card> byHearts = Comparator
                .comparingInt((Card c) -> Hearts.halfHearts(states.get(c.id())))
                .thenComparingDouble(c -> states.get(c.id()) == null ? 0 : fsrs.retrievability(states.get(c.id()), now))
                .thenComparing(Card::id);

        List<Card> pool = due.isEmpty() ? fitting : due;
        Comparator<Card> order = due.isEmpty() ? byHearts : byForgetting;
        pool = mixSubjects(pool, lastSubject);
        return pool.stream().min(order);
    }

    /** Drops the last subject's cards when another subject is in the pool. */
    static List<Card> mixSubjects(List<Card> pool, String lastSubject) {
        if (lastSubject == null) return pool;
        List<Card> other = new ArrayList<>();
        for (Card c : pool) if (!lastSubject.equals(c.subject())) other.add(c);
        return other.isEmpty() ? pool : other;
    }
}
