package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutoGraderTest {
    final List<String> newton = List.of("F = ma", "F=ma", "net force = mass times acceleration");

    @Test
    void normalizes() {
        assertEquals("powerhouse cell", AutoGrader.normalize("The Powerhouse of the Cell!"));
        assertEquals("f ma", AutoGrader.normalize("F = ma"));
    }

    @Test
    void acceptsExactAndPunctuation() {
        assertTrue(AutoGrader.isRight("f=ma", newton));
        assertTrue(AutoGrader.isRight("F = M A", newton));
        assertTrue(AutoGrader.isRight("Net force is mass times acceleration.", newton));
    }

    @Test
    void acceptsSmallTypos() {
        List<String> a = List.of("photosynthesis");
        assertTrue(AutoGrader.isRight("photosynthesys", a));
        assertTrue(AutoGrader.isRight("fotosynthesis", a));
        assertTrue(AutoGrader.isRight("Mitochondira", List.of("mitochondria")));
    }

    @Test
    void acceptsKeyWords() {
        List<String> a = List.of("powerhouse of the cell");
        assertTrue(AutoGrader.isRight("it is the powerhouse of a cell", a));
        assertTrue(AutoGrader.isRight("cell powerhouse", a));
    }

    @Test
    void rejectsWrong() {
        assertFalse(AutoGrader.isRight("respiration", List.of("photosynthesis")));
        assertFalse(AutoGrader.isRight("", newton));
        assertFalse(AutoGrader.isRight("the", List.of("the cell")));
        assertFalse(AutoGrader.isRight("powerhouse", List.of("powerhouse of the cell")));
        assertFalse(AutoGrader.isRight("cat", List.of("car")));
        assertFalse(AutoGrader.isRight("mass", newton));
    }
}
