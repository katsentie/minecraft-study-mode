package dev.recall.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RampTest {
    private static final List<Card> DECK = List.of(
            Card.typed("t1", "Civics", "4th", "Search order from a court", List.of("warrant", "search warrant")),
            Card.typed("t2", "Civics", "4th", "Enough facts to believe a crime happened", List.of("probable cause")),
            Card.typed("t3", "Civics", "5th", "Tried twice for one crime", List.of("double jeopardy")),
            Card.typed("t4", "Civics", "5th", "Taking property for public use", List.of("eminent domain")),
            Card.typed("t5", "Civics", "1st", "Clause: no official religion", List.of("establishment clause")),
            Card.choice("c1", "Civics", "4th", "Year ratified?", List.of("1791", "1776", "1865", "1789"), 0),
            Card.typed("x1", "Spanish", "Words", "Spanish for water", List.of("agua")));

    @Test
    void typedCardsRampFromTwoChoicesToTyping() {
        Card t1 = DECK.get(0);
        assertEquals(2, Ramp.lastStep(t1));

        Card easy = Ramp.present(t1, 0, DECK, new Random(1));
        assertEquals(2, easy.choices().size());
        assertEquals("Warrant", easy.rightChoice());

        Card harder = Ramp.present(t1, 1, DECK, new Random(1));
        assertEquals(4, harder.choices().size());
        assertEquals(t1.id(), harder.id());

        assertSame(t1, Ramp.present(t1, 2, DECK, new Random(1)));
    }

    @Test
    void wrongAnswersAreOtherTermsFromTheSameSubjectAndNeverRight() {
        for (int seed = 0; seed < 50; seed++) {
            Card c = Ramp.present(DECK.get(0), 1, DECK, new Random(seed));
            assertEquals(4, c.choices().size());
            assertEquals(4, c.choices().stream().distinct().count());
            for (String choice : c.choices().subList(1, 4)) {
                assertFalse(AutoGrader.isRight(choice, DECK.get(0).typed()), choice);
                assertFalse(choice.equals("Agua"), "other subjects never lend answers");
                assertFalse(choice.equals("1791"), "terms come before dates while there are enough");
            }
        }
    }

    @Test
    void choiceCardsStartWithTwoChoices() {
        Card c1 = DECK.get(5);
        assertEquals(1, Ramp.lastStep(c1));
        Card easy = Ramp.present(c1, 0, DECK, new Random(3));
        assertEquals(2, easy.choices().size());
        assertEquals("1791", easy.rightChoice());
        assertSame(c1, Ramp.present(c1, 1, DECK, new Random(3)));
    }

    @Test
    void stepsGoUpWhenRightAndBackWhenWrong() {
        Card t = DECK.get(0);
        assertEquals(1, Ramp.after(t, 0, true));
        assertEquals(2, Ramp.after(t, 2, true));
        assertEquals(1, Ramp.after(t, 2, false));
        assertEquals(0, Ramp.after(t, 0, false));
        // Recognising isn't recalling: easy steps can't rate Good.
        assertEquals(Rating.HARD, Ramp.cap(t, 0, Rating.GOOD));
        assertEquals(Rating.GOOD, Ramp.cap(t, 2, Rating.GOOD));
        assertEquals(Rating.AGAIN, Ramp.cap(t, 0, Rating.AGAIN));
    }

    @Test
    void aLoneCardCanOnlyBeTyped() {
        Card lone = DECK.get(6);
        assertSame(lone, Ramp.present(lone, 0, DECK, new Random(0)));
    }

    @Test
    void studyAsksNewCardsEasyAndHarderAfterRightAnswers() {
        Study study = new Study();
        long now = 1_000_000;
        study.addCards(DECK.subList(0, 6), now);
        Protocol.NextCard first = study.describe(DECK.get(0), now);
        assertEquals(0, first.step);
        assertEquals(2, first.lastStep);
        assertEquals(2, first.card.choices().size());

        for (int i = 0; i < 2; i++) {
            Protocol.NextCard n = study.describe(DECK.get(0), now);
            Protocol.Result r = new Protocol.Result();
            r.cardId = "t1";
            r.time = now;
            r.answerSeconds = 2;
            r.right = true;
            r.session = "s";
            r.kind = "death";
            r.step = n.step;
            study.result(r, now);
            now += 60_000;
        }
        Protocol.NextCard typed = study.describe(DECK.get(0), now);
        assertEquals(2, typed.step);
        assertTrue(typed.card.isTyped());
    }
}
