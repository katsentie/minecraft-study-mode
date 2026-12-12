package dev.recall.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Reads pasted flashcard text (no AI). Finds the separator between term and definition (tab,
 * " - ", colon, comma or dash, one card per line), or term and definition on alternating lines,
 * then turns each pair into a card.
 */
public final class Importer {
    public enum Format { TAB, SPACED_DASH, COLON, COMMA, DASH, ALTERNATING, NONE }

    public record Pair(String term, String definition) {
    }

    public record Parsed(Format format, List<Pair> pairs, int skippedLines) {
    }

    public record Result(List<Card> cards, int skipped, List<String> notes) {
    }

    private static final Set<String> HEADERS = Set.of("term", "definition", "front", "back", "question",
            "answer", "word", "meaning");

    private Importer() {
    }

    public static Parsed parse(String text) {
        List<String> lines = new ArrayList<>();
        for (String l : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            if (!l.isBlank()) lines.add(l.strip());
        }
        if (lines.isEmpty()) return new Parsed(Format.NONE, List.of(), 0);

        Format[] order = {Format.TAB, Format.SPACED_DASH, Format.COLON, Format.COMMA, Format.DASH};
        Format best = Format.NONE;
        int bestCount = 0;
        for (Format f : order) {
            int count = 0;
            for (String l : lines) if (split(l, f) != null) count++;
            // A separator wins if it splits at least 80% of lines, and more lines than any earlier one.
            if (count * 5 >= lines.size() * 4 && count > bestCount) {
                best = f;
                bestCount = count;
            }
        }
        if (best == Format.NONE) {
            if (lines.size() >= 2 && lines.size() % 2 == 0) {
                List<Pair> pairs = new ArrayList<>();
                for (int i = 0; i + 1 < lines.size(); i += 2) pairs.add(new Pair(lines.get(i), lines.get(i + 1)));
                return new Parsed(Format.ALTERNATING, dropHeader(pairs), 0);
            }
            return new Parsed(Format.NONE, List.of(), lines.size());
        }
        List<Pair> pairs = new ArrayList<>();
        int skipped = 0;
        for (String l : lines) {
            Pair p = split(l, best);
            if (p == null) skipped++;
            else pairs.add(p);
        }
        return new Parsed(best, dropHeader(pairs), skipped);
    }

    private static List<Pair> dropHeader(List<Pair> pairs) {
        if (!pairs.isEmpty()) {
            Pair first = pairs.get(0);
            if (HEADERS.contains(first.term().toLowerCase(Locale.ROOT))
                    && HEADERS.contains(first.definition().toLowerCase(Locale.ROOT))) {
                return new ArrayList<>(pairs.subList(1, pairs.size()));
            }
        }
        return pairs;
    }

    static Pair split(String line, Format f) {
        String[] parts = switch (f) {
            case TAB -> splitFirst(line, "\t");
            case SPACED_DASH -> splitAny(line, " - ", " – ", " — ");
            case COLON -> splitFirst(line, ":");
            case COMMA -> splitCsv(line);
            case DASH -> splitAny(line, "-", "–", "—");
            default -> null;
        };
        if (parts == null) return null;
        String a = unquote(parts[0].strip());
        String b = unquote(parts[1].strip());
        if (a.isEmpty() || b.isEmpty()) return null;
        return new Pair(a, b);
    }

    private static String[] splitFirst(String line, String sep) {
        int i = line.indexOf(sep);
        if (i <= 0 || i + sep.length() >= line.length()) return null;
        return new String[]{line.substring(0, i), line.substring(i + sep.length())};
    }

    private static String[] splitAny(String line, String... seps) {
        int best = -1;
        String bestSep = null;
        for (String s : seps) {
            int i = line.indexOf(s);
            if (i > 0 && (best < 0 || i < best)) {
                best = i;
                bestSep = s;
            }
        }
        return bestSep == null ? null : splitFirst(line, bestSep);
    }

    /** Splits a CSV line into two fields; quoted fields may hold commas. Extra fields are dropped. */
    private static String[] splitCsv(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (ch == ',' && !quoted) {
                fields.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        fields.add(cur.toString());
        if (fields.size() < 2) return null;
        return new String[]{fields.get(0), fields.get(1)};
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1).strip();
        return s;
    }

    /**
     * Turns pairs into cards. Ask with the longer side, answer with the shorter side. Answers of 5
     * characters or less become choice cards with up to 3 wrong choices taken from the other short
     * answers in the same set; everything else becomes a typed card.
     */
    public static Result toCards(List<Pair> pairs, String subject, String idPrefix) {
        List<String> shortAnswers = new ArrayList<>();
        for (Pair p : pairs) {
            String ans = shorter(p);
            if (ans.length() <= Card.CHOICE_MAX) shortAnswers.add(ans);
        }
        List<Card> cards = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int skipped = 0;
        int n = 0;
        for (Pair p : pairs) {
            String prompt = longer(p);
            String ans = shorter(p);
            String id = idPrefix + "-" + String.format(Locale.ROOT, "%03d", ++n);
            if (prompt.length() > Card.IMPORTED_PROMPT_MAX) {
                skipped++;
                notes.add("Skipped \"" + clip(prompt) + "\": both sides are over " + Card.IMPORTED_PROMPT_MAX + " characters.");
                continue;
            }
            if (ans.length() > Card.TYPED_MAX) {
                skipped++;
                notes.add("Skipped \"" + clip(prompt) + "\": answer over " + Card.TYPED_MAX + " characters.");
                continue;
            }
            Card card = null;
            if (ans.length() <= Card.CHOICE_MAX) {
                List<String> wrong = distractors(ans, shortAnswers, new Random(id.hashCode()));
                if (!wrong.isEmpty()) {
                    List<String> choices = new ArrayList<>();
                    choices.add(ans);
                    choices.addAll(wrong);
                    card = Card.choice(id, subject, subject, prompt, choices, 0);
                }
            }
            if (card == null) card = Card.typed(id, subject, subject, prompt, List.of(ans));
            cards.add(card);
        }
        return new Result(cards, skipped, notes);
    }

    private static List<String> distractors(String right, List<String> pool, Random random) {
        Set<String> options = new LinkedHashSet<>();
        for (String s : pool) if (!s.equalsIgnoreCase(right)) options.add(s);
        List<String> list = new ArrayList<>(options);
        java.util.Collections.shuffle(list, random);
        return list.subList(0, Math.min(3, list.size()));
    }

    private static String longer(Pair p) {
        return p.definition().length() > p.term().length() ? p.definition() : p.term();
    }

    private static String shorter(Pair p) {
        return p.definition().length() > p.term().length() ? p.term() : p.definition();
    }

    private static String clip(String s) {
        return s.length() <= 30 ? s : s.substring(0, 27) + "...";
    }

    /** A short id prefix from a subject name, like "spanish-verbs". */
    public static String slug(String subject) {
        String s = subject.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return s.isEmpty() ? "set" : s.length() > 24 ? s.substring(0, 24) : s;
    }
}
