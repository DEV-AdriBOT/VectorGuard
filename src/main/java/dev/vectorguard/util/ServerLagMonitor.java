package dev.vectorguard.util;

/** Measures server tick spacing to detect lag spikes and a rolling TPS. */
public final class ServerLagMonitor {
    private static final int WINDOW = 100;
    private static final double TICK_MS = 50.0D;

    private final double[] tickMs = new double[WINDOW];
    private int index;
    private int count;
    private double sumMs;
    private long lastNanos = -1L;

    /** Records a tick and returns the time since the previous one in milliseconds (0 on the first). */
    public double recordTick(long nowNanos) {
        if (lastNanos < 0) {
            lastNanos = nowNanos;
            return 0.0D;
        }

        double elapsed = (nowNanos - lastNanos) / 1_000_000.0D;
        lastNanos = nowNanos;

        if (count == WINDOW) {
            sumMs -= tickMs[index];
        } else {
            count++;
        }
        tickMs[index] = elapsed;
        sumMs += elapsed;
        index = (index + 1) % WINDOW;
        return elapsed;
    }

    /** Average ticks per second over the last 100 ticks, capped at 20. */
    public double getTps() {
        if (count == 0 || sumMs <= 0.0D) {
            return 20.0D;
        }
        return Math.min(20.0D, 1000.0D / (sumMs / count));
    }

    public static boolean isLagSpike(double tickMillis, double thresholdMillis) {
        return tickMillis > Math.max(TICK_MS, thresholdMillis);
    }
}
