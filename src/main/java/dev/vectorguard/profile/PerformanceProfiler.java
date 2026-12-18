package dev.vectorguard.profile;

import dev.vectorguard.VectorGuardPlugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * Lightweight tick-level profiler. Records per-tick processing time for
 * a configurable window and produces summary statistics on demand.
 */
public final class PerformanceProfiler {
    private final VectorGuardPlugin plugin;

    private volatile boolean active;
    private long windowEndTick;
    private long windowTicks;
    private final Deque<Double> tickTimesMs = new ArrayDeque<>();
    private int checkCallsTotal;

    public PerformanceProfiler(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Start profiling for the given number of seconds.
     */
    public void start(int seconds) {
        tickTimesMs.clear();
        checkCallsTotal = 0;
        windowTicks = seconds * 20L;
        windowEndTick = plugin.getCurrentTick() + windowTicks;
        active = true;
    }

    /**
     * Record a tick's processing time.
     */
    public void recordTick(double elapsedMs, int checkCalls) {
        if (!active) return;
        tickTimesMs.addLast(elapsedMs);
        checkCallsTotal += checkCalls;

        if (plugin.getCurrentTick() >= windowEndTick) {
            active = false;
        }
    }

    public boolean isActive() {
        return active;
    }

    /** True when a finished (or running) window has samples that summarize() can report. */
    public boolean hasData() {
        return !tickTimesMs.isEmpty();
    }

    /**
     * Returns a human-readable summary and resets.
     */
    public String summarize() {
        if (tickTimesMs.isEmpty()) {
            return "No profiling data collected.";
        }

        double sum = 0.0;
        double max = 0.0;
        for (double t : tickTimesMs) {
            sum += t;
            if (t > max) max = t;
        }

        double avg = sum / tickTimesMs.size();
        double checksPerTick = tickTimesMs.isEmpty() ? 0 : (double) checkCallsTotal / tickTimesMs.size();

        String result = String.format(Locale.ROOT,
            "Ticks=%d, Avg=%.3fms, Max=%.3fms, Checks/tick=%.1f",
            tickTimesMs.size(), avg, max, checksPerTick);

        tickTimesMs.clear();
        checkCallsTotal = 0;
        active = false;
        return result;
    }

    public double getAvgMs() {
        if (tickTimesMs.isEmpty()) return 0;
        double sum = 0;
        for (double t : tickTimesMs) sum += t;
        return sum / tickTimesMs.size();
    }

    public double getMaxMs() {
        double max = 0;
        for (double t : tickTimesMs) if (t > max) max = t;
        return max;
    }

    public double getChecksPerTick() {
        if (tickTimesMs.isEmpty()) return 0;
        return (double) checkCallsTotal / tickTimesMs.size();
    }
}
