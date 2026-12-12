package dev.recall.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SpokenTest {
    @Test
    void ordinalsAndNumbersBecomeWords() {
        assertEquals(List.of("first"), List.copyOf(Spoken.forms("1st")));
        assertEquals(List.of("fifteenth"), List.copyOf(Spoken.forms("15th")));
        assertEquals(List.of("twenty second"), List.copyOf(Spoken.forms("22nd")));
        assertTrue(Spoken.forms("1791").contains("seventeen ninety one"));
        assertTrue(Spoken.forms("1791").contains("one thousand seven hundred ninety one"));
        assertEquals(List.of("one hundred"), List.copyOf(Spoken.forms("100")));
    }

    @Test
    void punctuationIsDropped() {
        assertEquals(List.of("religion speech press assembly petition"),
                List.copyOf(Spoken.forms("Religion, speech, press, assembly, petition")));
        assertEquals(List.of("self incrimination"), List.copyOf(Spoken.forms("Self-incrimination")));
        assertTrue(Spoken.forms("!!!").isEmpty());
    }
}
