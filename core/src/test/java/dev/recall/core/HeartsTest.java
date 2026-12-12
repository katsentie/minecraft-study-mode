package dev.recall.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HeartsTest {
    @Test
    void zeroForNewTenAtTwentyOneDays() {
        assertEquals(0, Hearts.halfHearts(null));
        assertEquals(20, Hearts.halfHearts(new CardState(21, 5, 0, 0)));
        assertEquals(20, Hearts.halfHearts(new CardState(90, 5, 0, 0)));
        assertEquals(10, Hearts.halfHearts(new CardState(10.5, 5, 0, 0)));
        assertEquals(1, Hearts.halfHearts(new CardState(1.0, 5, 0, 0)));
    }

    @Test
    void tickOnAtFullOffBelowEight() {
        assertTrue(Hearts.ticked(false, 20));
        assertFalse(Hearts.ticked(false, 19));
        assertTrue(Hearts.ticked(true, 16));
        assertFalse(Hearts.ticked(true, 15));
    }

    @Test
    void hungerFullWhenNothingDue() {
        assertEquals(20, Hunger.halfFood(0, 0));
        assertEquals(0, Hunger.halfFood(0, 5));
        assertEquals(10, Hunger.halfFood(2.5, 5));
        Card typed = Card.typed("t", "S", "T", "Q", java.util.List.of("a"));
        assertEquals(0, Hunger.cardProgress(typed, null));
        CardState known = new CardState(Hearts.FULL_DAYS, 5, 0, 0);
        known.step = 2;
        assertEquals(1.0, Hunger.cardProgress(typed, known), 1e-9);
        known.step = 1;
        assertEquals(0.75, Hunger.cardProgress(typed, known), 1e-9);
    }
}
