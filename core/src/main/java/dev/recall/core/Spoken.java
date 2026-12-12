package dev.recall.core;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ways to say an answer out loud, for voice answers. Speech recognizers match words, so "1st"
 * becomes "first" and "1791" becomes "seventeen ninety one" (and "one thousand seven hundred
 * ninety one"); other punctuation is dropped.
 */
public final class Spoken {
    private static final String[] ONES = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
    private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
    private static final Pattern ORDINAL = Pattern.compile("(?i)\\b(\\d+)(st|nd|rd|th)\\b");
    private static final Pattern NUMBER = Pattern.compile("\\b\\d+\\b");

    private Spoken() {
    }

    /** Every way to say this answer, plainest first. Empty if it has nothing sayable. */
    public static Set<String> forms(String answer) {
        Set<String> out = new LinkedHashSet<>();
        if (answer == null) return out;
        String base = ORDINAL.matcher(answer).replaceAll(m -> ordinal(Integer.parseInt(m.group(1))));
        add(out, replaceNumbers(base, false));
        add(out, replaceNumbers(base, true));
        return out;
    }

    /** Words for a slot number, 1 to 9: "one", "two"... */
    public static String slotWord(int oneBased) {
        return ONES[oneBased];
    }

    private static void add(Set<String> out, String s) {
        String clean = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z' ]", " ").replaceAll("\\s+", " ").strip();
        if (!clean.isEmpty()) out.add(clean);
    }

    private static String replaceNumbers(String s, boolean yearStyle) {
        Matcher m = NUMBER.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String digits = m.group();
            String words;
            if (digits.length() > 7) words = digits.chars().mapToObj(c -> ONES[c - '0']).reduce((a, b) -> a + " " + b).orElse("");
            else {
                int n = Integer.parseInt(digits);
                words = yearStyle && n >= 1100 && n <= 2099 && n % 100 != 0 ? cardinal(n / 100) + " " + cardinal(n % 100) : cardinal(n);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(words));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String cardinal(int n) {
        if (n < 20) return ONES[n];
        if (n < 100) return TENS[n / 10] + (n % 10 == 0 ? "" : " " + ONES[n % 10]);
        if (n < 1000) return ONES[n / 100] + " hundred" + (n % 100 == 0 ? "" : " " + cardinal(n % 100));
        if (n < 1_000_000) return cardinal(n / 1000) + " thousand" + (n % 1000 == 0 ? "" : " " + cardinal(n % 1000));
        return cardinal(n / 1_000_000) + " million" + (n % 1_000_000 == 0 ? "" : " " + cardinal(n % 1_000_000));
    }

    static String ordinal(int n) {
        String c = cardinal(n);
        int space = c.lastIndexOf(' ');
        String head = space < 0 ? "" : c.substring(0, space + 1);
        String last = c.substring(space + 1);
        String ord = switch (last) {
            case "one" -> "first";
            case "two" -> "second";
            case "three" -> "third";
            case "five" -> "fifth";
            case "eight" -> "eighth";
            case "nine" -> "ninth";
            case "twelve" -> "twelfth";
            default -> last.endsWith("y") ? last.substring(0, last.length() - 1) + "ieth" : last + "th";
        };
        return head + ord;
    }
}
