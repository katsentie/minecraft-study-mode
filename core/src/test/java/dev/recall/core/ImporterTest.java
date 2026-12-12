package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImporterTest {
    @Test
    void tab() {
        var p = Importer.parse("hola\thello\nadios\tgoodbye\ngato\tcat\n");
        assertEquals(Importer.Format.TAB, p.format());
        assertEquals(3, p.pairs().size());
        assertEquals("gato", p.pairs().get(2).term());
    }

    @Test
    void commaWithQuotesAndHeader() {
        var p = Importer.parse("term,definition\n\"Paris\",\"capital of France, on the Seine\"\nBerlin,capital of Germany");
        assertEquals(Importer.Format.COMMA, p.format());
        assertEquals(2, p.pairs().size());
        assertEquals("capital of France, on the Seine", p.pairs().get(0).definition());
    }

    @Test
    void dashAndSpacedDash() {
        var spaced = Importer.parse("mitosis - cell division\nosmosis - water moving through a membrane");
        assertEquals(Importer.Format.SPACED_DASH, spaced.format());
        assertEquals("osmosis", spaced.pairs().get(1).term());
        var dash = Importer.parse("H-hydrogen\nHe-helium\nLi-lithium");
        assertEquals(Importer.Format.DASH, dash.format());
        assertEquals("helium", dash.pairs().get(1).definition());
    }

    @Test
    void colon() {
        var p = Importer.parse("1789: French Revolution starts\n1815: Battle of Waterloo");
        assertEquals(Importer.Format.COLON, p.format());
        assertEquals("1815", p.pairs().get(1).term());
    }

    @Test
    void alternatingLines() {
        var p = Importer.parse("Mitochondria\nPowerhouse of the cell, makes ATP\nRibosome\nBuilds proteins\n");
        assertEquals(Importer.Format.ALTERNATING, p.format());
        assertEquals(2, p.pairs().size());
        assertEquals("Builds proteins", p.pairs().get(1).definition());
    }

    @Test
    void shortAnswersBecomeChoiceCardsLongOnesTyped() {
        var pairs = Importer.parse("""
                Hydrogen\tH
                Helium\tHe
                Lithium\tLi
                Carbon\tC
                The force that pulls things toward Earth\tuniversal gravitation
                """).pairs();
        var result = Importer.toCards(pairs, "Chemistry", "chem");
        assertEquals(5, result.cards().size());
        Card h = result.cards().get(0);
        assertEquals("Hydrogen", h.prompt());
        assertFalse(h.isTyped());
        assertEquals("H", h.rightChoice());
        assertEquals(4, h.choices().size());
        assertTrue(h.problems(Card.IMPORTED_PROMPT_MAX).isEmpty());
        Card g = result.cards().get(4);
        assertTrue(g.isTyped());
        assertEquals("The force that pulls things toward Earth", g.prompt());
        assertEquals(List.of("universal gravitation"), g.typed());
    }

    @Test
    void loneShortAnswerFallsBackToTyped() {
        var r = Importer.toCards(List.of(new Importer.Pair("Capital of France", "Paris")), "Geo", "geo");
        assertTrue(r.cards().get(0).isTyped());
    }

    @Test
    void nothingRecognizable() {
        assertEquals(Importer.Format.NONE, Importer.parse("just one line of notes").format());
    }
}
