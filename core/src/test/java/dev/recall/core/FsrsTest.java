package dev.recall.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Values printed by tools/fsrs_reference.py with py-fsrs 6.3.4 (no steps, no fuzzing). */
class FsrsTest {
    // {days after previous review, rating, stability, difficulty, interval days}
    static final double[][][] HISTORIES = {
            {{0, 3, 2.3065, 2.118103970459016, 2}, {3, 3, 13.826903694354568, 2.111214235785395, 14}, {8, 3, 42.06296042817041, 2.1043313908464483, 42}, {20, 3, 102.95903381837414, 2.0974554287524403, 103}},
            {{0, 1, 0.212, 6.4133, 1}, {1, 3, 1.8867876195204154, 6.402115069296838, 2}, {3, 2, 5.345705624886858, 7.596784690858309, 5}, {5, 4, 18.5772485692093, 6.7789704936734, 19}},
            {{0, 3, 2.3065, 2.118103970459016, 2}, {4, 1, 0.6614165256503188, 7.394502741279718, 1}, {1, 3, 2.4844061808737314, 7.382336607835277, 2}, {2, 3, 6.034349193475232, 7.37018264052428, 6}, {7, 3, 15.742545193968583, 7.358040827180594, 16}},
            {{0, 4, 8.2956, 1.0, 8}, {15, 3, 54.86091811184657, 1.0, 55}, {40, 1, 3.180145488700336, 7.0269895692968385, 3}, {0, 3, 3.180145488700336, 7.0151909490243805, 3}},
            {{0, 2, 1.2931, 5.112170705601056, 1}, {2, 2, 4.469455348270163, 6.7404595108297, 4}, {5, 3, 13.12005993138343, 6.728947420615708, 13}, {0, 3, 13.12005993138343, 6.717446842491931, 13}, {12, 1, 1.5498807726509403, 8.906275467785408, 2}},
    };

    @Test
    void matchesPyFsrsReference() {
        Fsrs fsrs = new Fsrs();
        long start = 1_767_268_800_000L; // 2026-01-01T12:00Z
        for (double[][] history : HISTORIES) {
            CardState s = null;
            long t = start;
            for (double[] step : history) {
                t += (long) step[0] * Fsrs.DAY_MS;
                s = fsrs.review(s, Rating.values()[(int) step[1] - 1], t);
                assertEquals(step[2], s.stability, 1e-9, "stability");
                assertEquals(step[3], s.difficulty, 1e-9, "difficulty");
                assertEquals((long) step[4], (s.due - t) / Fsrs.DAY_MS, "interval");
            }
        }
    }

    @Test
    void retrievabilityFallsOverTime() {
        Fsrs fsrs = new Fsrs();
        CardState s = fsrs.review(null, Rating.GOOD, 0);
        assertEquals(1.0, fsrs.retrievability(s, 0), 1e-12);
        assertTrue(fsrs.retrievability(s, 10 * Fsrs.DAY_MS) < fsrs.retrievability(s, Fsrs.DAY_MS));
        assertEquals(0.0, fsrs.retrievability(null, 0));
    }
}
