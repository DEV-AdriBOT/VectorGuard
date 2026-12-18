package dev.vectorguard.check.combat;

import java.util.ArrayDeque;
import java.util.Deque;

/** Evaluates only distinct server ticks and never counts a flagged sample twice. */
final class DetonationCadence {
    private final int sampleSize;
    private final int maxGap;
    private final int maxSpread;
    private final Deque<Long> ticks = new ArrayDeque<>();
    private long lastTick = -1;

    DetonationCadence(int sampleSize, int maxGap, int maxSpread) {
        this.sampleSize = sampleSize;
        this.maxGap = maxGap;
        this.maxSpread = maxSpread;
    }

    boolean record(long tick) {
        if (tick <= lastTick) return false;
        if (tick - lastTick > maxGap) ticks.clear();
        lastTick = tick;
        ticks.addLast(tick);
        if (ticks.size() < sampleSize) return false;

        long previous = ticks.removeFirst();
        long min = Long.MAX_VALUE;
        long max = 0;
        for (long current : ticks) {
            long gap = current - previous;
            min = Math.min(min, gap);
            max = Math.max(max, gap);
            previous = current;
        }
        if (max - min > maxSpread) return false;

        ticks.clear();
        return true;
    }
}
