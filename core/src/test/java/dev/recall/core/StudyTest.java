package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudyTest {
    static Protocol.Result result(String id, boolean right, double seconds, boolean skipped) {
        Protocol.Result r = new Protocol.Result();
        r.cardId = id;
        r.right = right;
        r.answerSeconds = seconds;
        r.skipped = skipped;
        r.session = "s1";
        r.kind = "death";
        r.pauseSeconds = 8;
        return r;
    }

    /** Picks ids that are not held out, so they can show in game. */
    static List<Card> cards(String subject, int n) {
        var out = new java.util.ArrayList<Card>();
        int i = 0;
        while (out.size() < n) {
            String id = subject + "-" + i++;
            if (!Holdout.heldOut(id)) out.add(Card.choice(id, subject, subject, "Q " + id, List.of("a", "b"), 0));
        }
        return out;
    }

    @Test
    void confidentMistakeComesBackThisSessionAndByTomorrow() {
        Study study = new Study();
        long now = 10 * Fsrs.DAY_MS;
        study.addCards(cards("A", 6), now);
        String first = study.next(10, now, "s1").orElseThrow().card.id();
        study.result(result(first, false, 0.5, false), now);
        assertTrue(study.data.states.get(first).due <= now + Fsrs.DAY_MS);
        boolean back = false;
        for (int i = 0; i < 4 && !back; i++) {
            String id = study.next(10, now, "s1").orElseThrow().card.id();
            if (id.equals(first)) back = true;
            else study.result(result(id, true, 2, false), now);
        }
        assertTrue(back, "confident mistake should come back later in the session");
    }

    @Test
    void editKeepsProgressAndDeleteForgetsIt() {
        Study study = new Study();
        long now = 3 * Fsrs.DAY_MS;
        study.addCards(cards("A", 2), now);
        String id = study.data.cards.get(0).id();
        Protocol.Result answered = result(id, true, 2, false);
        answered.time = now;
        study.result(answered, now);
        Card edited = new Card(id, "A", "A", "New question?", List.of("x", "y"), 1, null, true, "graph.png", "Because.");
        study.saveCard(edited, now);
        assertEquals(2, study.data.cards.size());
        assertEquals("New question?", study.card(id).prompt());
        assertNotNull(study.data.states.get(id));

        Protocol.Book book = study.book(now);
        assertEquals(2, book.total);
        assertEquals(1, book.learning);
        assertEquals(1, book.fresh);
        assertEquals(1, book.reviewedToday);
        assertEquals(1, book.rightToday);
        assertEquals(1, book.streakDays);
        Protocol.Item item = book.subjects.get(0).topics.get(0).items.get(0);
        assertEquals("graph.png", item.image);
        assertEquals("Because.", item.note);
        assertEquals(1, item.reviews);

        assertTrue(study.deleteCard(id));
        assertNull(study.card(id));
        assertNull(study.data.states.get(id));
        assertFalse(study.deleteCard(id));
    }

    @Test
    void pausedSubjectsAreNeverPicked() {
        Study study = new Study();
        long now = 0;
        study.addCards(cards("History", 4), now);
        study.addCards(cards("Spanish", 4), now);
        study.data.settings.pausedSubjects.add("Spanish");
        List<Protocol.NextCard> q = study.queue(30, now, "s1", 8);
        assertEquals(4, q.size());
        assertTrue(q.stream().allMatch(n -> n.card.subject().equals("History")));
        study.data.settings.pausedSubjects.clear();
        assertEquals(8, study.queue(30, now, "s1", 8).size());
    }

    @Test
    void imageAndNoteSurviveDeckFiles() {
        Card c = new Card("i1", "Math", "Graphs", "Which graph is y = x^2?", List.of("A", "B"), 0, null, true, "parabola.png", "It opens upward.");
        Card back = DeckIO.read(DeckIO.write(List.of(c)), Card.PROMPT_MAX).cards().get(0);
        assertEquals(c, back);
        Card plain = DeckIO.read("[{\"id\":\"p\",\"subject\":\"S\",\"prompt\":\"Q\",\"typed\":[\"a\"]}]", Card.PROMPT_MAX).cards().get(0);
        assertNull(plain.image());
        assertNull(plain.note());
    }

    @Test
    void skipLeavesCardDue() {
        Study study = new Study();
        long now = 0;
        study.addCards(cards("A", 1), now);
        String id = study.next(10, now, "s1").orElseThrow().card.id();
        study.result(result(id, false, 1, true), now);
        assertNull(study.data.states.get(id));
        assertEquals(id, study.next(10, now, "s1").orElseThrow().card.id());
    }

    @Test
    void heldOutCardsNeverShowInGame() {
        Study study = new Study();
        var held = new java.util.ArrayList<Card>();
        for (int i = 0; held.size() < 3; i++) {
            String id = "h-" + i;
            if (Holdout.heldOut(id)) held.add(Card.choice(id, "H", "H", "Q", List.of("a", "b"), 0));
        }
        study.addCards(held, 0);
        assertTrue(study.next(30, 0, "s").isEmpty());
    }

    @Test
    void dataRoundTripsThroughJson() {
        Study study = new Study();
        study.addCards(cards("A", 3), 0);
        String id = study.next(10, 0, "s1").orElseThrow().card.id();
        study.result(result(id, true, 2, false), 0);
        study.death(new DeathEvent("s1", 0, "mc.example", 7.5, true));
        String json = DeckIO.GSON.toJson(study.data);
        Study.Data back = DeckIO.GSON.fromJson(json, Study.Data.class);
        assertEquals(3, back.cards.size());
        assertEquals(study.data.states.get(id).stability, back.states.get(id).stability);
        assertEquals(7.5, back.stats.pause("mc.example"));
        assertEquals(1, back.log.size());
    }

    @Test
    void bookAndLevel() {
        Study study = new Study();
        study.addCards(cards("A", 2), 0);
        String id = study.data.cards.get(0).id();
        CardState strong = new CardState(30, 3, 0, 40 * Fsrs.DAY_MS);
        strong.ticked = true;
        study.data.states.put(id, strong);
        assertEquals(1, study.level());
        Protocol.Book book = study.book(0);
        assertEquals("A", book.subjects.get(0).name);
        assertTrue(book.subjects.get(0).topics.get(0).items.get(0).ticked);
    }

    @Test
    void pendingNeedsApproval() {
        Study study = new Study();
        study.addPending(List.of(Card.typed("d1", "Bio", "Cells", "What makes ATP?", List.of("mitochondria"))));
        assertTrue(study.next(30, 0, "s").isEmpty());
        assertTrue(study.approve("d1", 0));
        assertEquals(1, study.data.cards.size());
        assertTrue(study.data.cards.get(0).approved());
    }
}
