package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MiscTest {
    @Test
    void deckJsonReadsPlanExamples() {
        String json = """
                [{"id":"calc-power-01","subject":"Calculus","topic":"Power rule","prompt":"Derivative of x²?",
                  "choices":["2x","x","x³","2"],"answer":0,"approved":true},
                 {"id":"phys-newton-02","subject":"Physics","topic":"Newton's laws","prompt":"Newton's 2nd law?",
                  "typed":["F = ma","F=ma","net force = mass times acceleration"],"approved":true},
                 {"id":"bad","subject":"X","prompt":"Q","choices":["muchtoolongforaslot"],"answer":0}]
                """;
        DeckIO.Loaded l = DeckIO.read(json, Card.PROMPT_MAX);
        assertEquals(2, l.cards().size());
        assertEquals(1, l.problems().size());
        assertEquals("2x", l.cards().get(0).rightChoice());
        assertTrue(l.cards().get(1).isTyped());
        DeckIO.Loaded again = DeckIO.read(DeckIO.write(l.cards()), Card.PROMPT_MAX);
        assertEquals(l.cards(), again.cards());
    }

    @Test
    void hudScaleFallsBack() {
        assertEquals(3, HudMath.scale(3, 1000));
        assertEquals(2, HudMath.scale(3, 500));
        assertEquals(2, HudMath.scale(2, 427));
        assertEquals(1, HudMath.scale(2, 300));
        assertEquals(3, HudMath.scale(3, 1000, 400));
        assertEquals(2, HudMath.scale(3, 1000, 240));
        assertEquals(1, HudMath.scale(3, 1000, 150));
        assertEquals(HudMath.TitleSize.TITLE, HudMath.titleSize(80, 427));
        assertEquals(HudMath.TitleSize.SUBTITLE, HudMath.titleSize(300, 427));
        assertEquals(HudMath.TitleSize.SMALL, HudMath.titleSize(500, 427));
        assertEquals(1f, HudMath.slide(150, 150, true));
        assertEquals(0f, HudMath.slide(0, 150, true));
    }

    @Test
    void cardHudPixelSizeIsOneStepUpAndFits() {
        // GUI scale 2, HUD scale 2: 5 screen pixels per sprite pixel (2.5x), a bit bigger than 2x.
        assertEquals(5, HudMath.pixelSize(2, 2, 1920, 1080));
        assertEquals(8, HudMath.pixelSize(2, 3, 2560, 1440));
        // Too narrow for 5: shrinks, but never below the normal HUD.
        assertEquals(4, HudMath.pixelSize(2, 2, 854, 1080));
        assertEquals(2, HudMath.pixelSize(2, 2, 300, 200));
    }

    @Test
    void answersShareTheNineSlots() {
        // Four short answers: two slots each, the ninth slot left off.
        assertArrayEquals(new int[] {2, 2, 2, 2}, HudMath.slotSpans(new int[] {12, 6, 12, 6}, 9));
        // A long word takes the spare slot.
        assertArrayEquals(new int[] {2, 3, 2, 2}, HudMath.slotSpans(new int[] {12, 60, 12, 6}, 9));
        assertArrayEquals(new int[] {3, 3, 3}, HudMath.slotSpans(new int[] {6, 6, 6}, 9));
        assertArrayEquals(new int[] {4, 4}, HudMath.slotSpans(new int[] {6, 6}, 9));
        assertArrayEquals(new int[] {5, 4}, HudMath.slotSpans(new int[] {90, 6}, 9));
        assertEquals(0, HudMath.slotSpans(new int[0], 9).length);
    }

    @Test
    void timerCountsDownWholeSeconds() {
        assertEquals(20, HudMath.secondsLeft(1f, 20));
        assertEquals(10, HudMath.secondsLeft(0.5f, 20));
        assertEquals(1, HudMath.secondsLeft(0.01f, 20));
        assertEquals(0, HudMath.secondsLeft(0f, 20));
    }

    @Test
    void holdoutIsAboutOneInFiveAndQuizUsesBothGroups() {
        int held = 0;
        for (int i = 0; i < 5000; i++) if (Holdout.heldOut("card-" + i)) held++;
        assertTrue(held > 850 && held < 1150, "held " + held);

        List<Card> cards = new java.util.ArrayList<>();
        Map<String, Long> added = new HashMap<>();
        for (int i = 0; i < 60; i++) {
            Card c = Card.choice("q" + i, "S", "S", "Q", List.of("a", "b"), 0);
            cards.add(c);
            added.put(c.id(), 0L);
        }
        long now = 20 * Fsrs.DAY_MS;
        Holdout.Quiz quiz = Holdout.quiz(cards, added, new HashSet<>(), now, 5, 1);
        assertEquals(5, quiz.heldOut().size());
        assertEquals(5, quiz.reviewed().size());
        quiz.heldOut().forEach(c -> assertTrue(Holdout.heldOut(c.id())));
        quiz.reviewed().forEach(c -> assertFalse(Holdout.heldOut(c.id())));
        assertTrue(Holdout.quiz(cards, added, new HashSet<>(), 5 * Fsrs.DAY_MS, 5, 1).isEmpty());
    }

    @Test
    void csvExport() {
        var log = List.of(new ReviewEntry("c1", 0, 8, 2.5, "2x", true, false, "s1", "death"),
                new ReviewEntry("c2", 1000, 8, 3, null, false, false, "s1", "death"));
        String csv = CsvExport.reviews(log);
        assertTrue(csv.startsWith("card_id,time,"));
        assertTrue(csv.contains("c1,1970-01-01T00:00:00Z,8.00,2.50,2x,true,false,s1,death"));
        String deaths = CsvExport.deathsPerSession(List.of(new DeathEvent("s1", 0, "srv", 8, true),
                new DeathEvent("s1", 5, "srv", 8, false)), log);
        assertTrue(deaths.contains("s1,1970-01-01T00:00:00Z,2,1,1"));
        assertEquals("\"a,b\"", CsvExport.cell("a,b"));
    }
}
