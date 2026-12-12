package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SelectorTest {
    final Fsrs fsrs = new Fsrs();
    final Selector selector = new Selector(fsrs);
    final long now = 100 * Fsrs.DAY_MS;

    static Card choice(String id, String subject) {
        return Card.choice(id, subject, subject, "Q " + id, List.of("a", "b"), 0);
    }

    static Card typed(String id, String subject) {
        return Card.typed(id, subject, subject, "Q " + id, List.of("long answer"));
    }

    CardState dueState(double stability, long daysAgo) {
        CardState s = new CardState(stability, 5, now - daysAgo * Fsrs.DAY_MS, now - 1);
        return s;
    }

    @Test
    void neverReturnsCardThatDoesNotFit() {
        Random r = new Random(7);
        for (int round = 0; round < 500; round++) {
            AnswerStats stats = new AnswerStats();
            for (int i = 0; i < 5; i++) stats.choiceSeconds.add(1 + r.nextDouble() * 6);
            for (int i = 0; i < 5; i++) stats.typedSeconds.add(3 + r.nextDouble() * 15);
            List<Card> cards = new ArrayList<>();
            Map<String, CardState> states = new HashMap<>();
            for (int i = 0; i < 20; i++) {
                Card c = r.nextBoolean() ? choice("c" + i, "S" + r.nextInt(3)) : typed("c" + i, "S" + r.nextInt(3));
                cards.add(c);
                if (r.nextBoolean()) states.put(c.id(), dueState(1 + r.nextDouble() * 30, r.nextInt(40)));
            }
            double seconds = r.nextDouble() * 20;
            Optional<Card> pick = selector.pick(cards, states, stats, seconds, now, null, Set.of(), Set.of());
            // A typed card still on a choice step is timed like a choice card.
            java.util.function.ToDoubleFunction<Card> time = c -> stats.answerSeconds(Ramp.timedAs(c, Ramp.step(c, states.get(c.id()))));
            pick.ifPresent(c -> assertTrue(time.applyAsDouble(c) * 1.5 <= seconds, "picked a card that doesn't fit"));
            boolean anyFits = cards.stream().anyMatch(c -> time.applyAsDouble(c) * 1.5 <= seconds);
            assertEquals(anyFits, pick.isPresent());
        }
    }

    @Test
    void typedCardsUseTheirOwnMedian() {
        AnswerStats stats = new AnswerStats();
        stats.choiceSeconds.add(2);
        stats.typedSeconds.add(10);
        List<Card> cards = List.of(typed("t", "A"), choice("c", "A"));
        Optional<Card> pick = selector.pick(cards, Map.of(), stats, 6, now, null, Set.of(), Set.of());
        assertEquals("c", pick.orElseThrow().id());
    }

    @Test
    void dueFirstMostForgottenFirst() {
        AnswerStats stats = new AnswerStats();
        List<Card> cards = List.of(choice("fresh", "A"), choice("old", "A"), choice("notdue", "A"), choice("new", "A"));
        Map<String, CardState> states = new HashMap<>();
        states.put("fresh", dueState(10, 2));
        states.put("old", dueState(10, 30));
        CardState later = new CardState(10, 5, now, now + Fsrs.DAY_MS);
        states.put("notdue", later);
        assertEquals("old", selector.pick(cards, states, stats, 10, now, null, Set.of(), Set.of()).orElseThrow().id());
    }

    @Test
    void nothingDueMeansFewestHearts() {
        AnswerStats stats = new AnswerStats();
        List<Card> cards = List.of(choice("strong", "A"), choice("weak", "A"));
        Map<String, CardState> states = new HashMap<>();
        states.put("strong", new CardState(20, 5, now, now + 5 * Fsrs.DAY_MS));
        states.put("weak", new CardState(2, 5, now, now + 2 * Fsrs.DAY_MS));
        assertEquals("weak", selector.pick(cards, states, stats, 10, now, null, Set.of(), Set.of()).orElseThrow().id());
    }

    @Test
    void mixingNeverRepeatsSubjectWhenAnotherIsDue() {
        Random r = new Random(11);
        AnswerStats stats = new AnswerStats();
        for (int round = 0; round < 300; round++) {
            List<Card> cards = new ArrayList<>();
            Map<String, CardState> states = new HashMap<>();
            for (int i = 0; i < 12; i++) {
                Card c = choice("c" + i, "S" + r.nextInt(3));
                cards.add(c);
                if (r.nextInt(3) > 0) states.put(c.id(), dueState(1 + r.nextDouble() * 20, r.nextInt(30)));
            }
            String last = "S" + r.nextInt(3);
            Card pick = selector.pick(cards, states, stats, 30, now, last, Set.of(), Set.of()).orElseThrow();
            boolean otherDue = cards.stream().anyMatch(c -> states.containsKey(c.id()) && !c.subject().equals(last));
            if (otherDue) assertNotEquals(last, pick.subject());
        }
    }

    @Test
    void relearnCountsAsDueAndExcludedNeverShows() {
        AnswerStats stats = new AnswerStats();
        List<Card> cards = List.of(choice("a", "A"), choice("b", "B"));
        Map<String, CardState> states = new HashMap<>();
        states.put("a", new CardState(5, 5, now, now + Fsrs.DAY_MS));
        states.put("b", new CardState(5, 5, now, now + Fsrs.DAY_MS));
        assertEquals("b", selector.pick(cards, states, stats, 10, now, null, Set.of("b"), Set.of()).orElseThrow().id());
        assertEquals("b", selector.pick(cards, states, stats, 10, now, null, Set.of(), Set.of("a")).orElseThrow().id());
    }
}
