package dev.recall.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Grades typed answers without AI: lowercase both sides, drop punctuation and filler words, then
 * accept a small typo distance, or an answer that contains every key word of an accepted answer.
 */
public final class AutoGrader {
    public static final Set<String> FILLER = Set.of("a", "an", "the", "is", "of");

    private AutoGrader() {
    }

    public static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        n = n.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (n.isEmpty()) return "";
        List<String> words = new ArrayList<>();
        for (String w : n.split(" ")) if (!FILLER.contains(w)) words.add(w);
        return String.join(" ", words);
    }

    /** How many typos an answer of this length may have. */
    static int allowedTypos(int length) {
        if (length <= 3) return 0;
        if (length <= 7) return 1;
        return 2;
    }

    public static boolean isRight(String given, List<String> accepted) {
        String g = normalize(given);
        if (g.isEmpty()) return false;
        for (String a : accepted) {
            String n = normalize(a);
            if (n.isEmpty()) continue;
            if (g.equals(n)) return true;
            if (g.replace(" ", "").equals(n.replace(" ", ""))) return true;
            if (levenshtein(g, n) <= allowedTypos(n.length())) return true;
            if (containsKeyWords(g, n)) return true;
        }
        return false;
    }

    /** Every word of the accepted answer appears in the given answer (each word may have a small typo). */
    static boolean containsKeyWords(String given, String accepted) {
        String[] keys = accepted.split(" ");
        if (keys.length < 2) {
            // A one-word answer counts if that word appears among the given words.
            return Arrays.stream(given.split(" ")).anyMatch(w -> wordMatches(w, keys[0]));
        }
        String[] words = given.split(" ");
        for (String k : keys) {
            boolean found = false;
            for (String w : words) {
                if (wordMatches(w, k)) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    private static boolean wordMatches(String word, String key) {
        if (word.equals(key)) return true;
        return key.length() >= 5 && levenshtein(word, key) <= 1;
    }

    public static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
