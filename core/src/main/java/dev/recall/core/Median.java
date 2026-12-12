package dev.recall.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Running median over the last few samples, with a default until the first sample. */
public final class Median {
    public static final int WINDOW = 50;
    public final ArrayDeque<Double> samples = new ArrayDeque<>();
    public double fallback;

    public Median() {
    }

    public Median(double fallback) {
        this.fallback = fallback;
    }

    public void add(double value) {
        if (!(value >= 0) || Double.isInfinite(value)) return;
        samples.addLast(value);
        while (samples.size() > WINDOW) samples.removeFirst();
    }

    public double get() {
        if (samples.isEmpty()) return fallback;
        List<Double> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    public int count() {
        return samples.size();
    }
}
