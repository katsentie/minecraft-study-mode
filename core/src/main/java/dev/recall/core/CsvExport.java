package dev.recall.core;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** CSV export of review logs and of deaths per session. */
public final class CsvExport {
    private CsvExport() {
    }

    public static String reviews(List<ReviewEntry> log) {
        StringBuilder sb = new StringBuilder("card_id,time,pause_seconds,answer_seconds,picked,right,skipped,session,kind\n");
        for (ReviewEntry e : log) {
            sb.append(cell(e.cardId())).append(',')
                    .append(Instant.ofEpochMilli(e.time())).append(',')
                    .append(num(e.pauseSeconds())).append(',')
                    .append(num(e.answerSeconds())).append(',')
                    .append(cell(e.picked())).append(',')
                    .append(e.right()).append(',')
                    .append(e.skipped()).append(',')
                    .append(cell(e.session())).append(',')
                    .append(cell(e.kind())).append('\n');
        }
        return sb.toString();
    }

    /** One row per session: deaths, cards shown, cards answered right, and when it started. */
    public static String deathsPerSession(List<DeathEvent> deaths, List<ReviewEntry> log) {
        Map<String, long[]> rows = new LinkedHashMap<>();
        for (DeathEvent d : deaths) {
            long[] r = rows.computeIfAbsent(d.session(), k -> new long[]{d.time(), 0, 0, 0});
            r[0] = Math.min(r[0], d.time());
            r[1]++;
            if (d.cardShown()) r[2]++;
        }
        for (ReviewEntry e : log) {
            long[] r = rows.get(e.session());
            if (r != null && e.right() && "death".equals(e.kind())) r[3]++;
        }
        StringBuilder sb = new StringBuilder("session,started,deaths,cards_shown,right\n");
        rows.forEach((s, r) -> sb.append(cell(s)).append(',').append(Instant.ofEpochMilli(r[0])).append(',')
                .append(r[1]).append(',').append(r[2]).append(',').append(r[3]).append('\n'));
        return sb.toString();
    }

    static String cell(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) return '"' + s.replace("\"", "\"\"") + '"';
        return s;
    }

    private static String num(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }
}
