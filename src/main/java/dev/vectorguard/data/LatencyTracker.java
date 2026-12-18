package dev.vectorguard.data;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Round-trip times of our ping transactions, used to skip evaluation while a connection is unstable.
 *
 * Jitter is the smoothed change between consecutive round trips (as in RFC 3550), so a steady
 * high ping is stable while a connection whose delay keeps swinging is not. A sudden RTT jump,
 * or a ping that stays unanswered, marks the connection unstable for a hold period.
 * Called from the network thread (sent/pong) and the main thread (isStable), hence synchronized.
 */
public final class LatencyTracker {
    private static final int MAX_OUTSTANDING = 64;

    /** All times in milliseconds. */
    public record Settings(double maxJitterMs, long spikeMs, long stallMs, long holdMs) {
    }

    private final LinkedHashMap<Integer, Long> outstanding = new LinkedHashMap<>();
    private double jitterMs;
    private long lastRttMs = -1L;
    private long unstableUntilMillis;
    private int samples;

    public synchronized void onSent(int id, long nowMillis) {
        outstanding.put(id, nowMillis);
        if (outstanding.size() > MAX_OUTSTANDING) {
            Iterator<Long> oldest = outstanding.values().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    /** Returns the round trip in ms, or -1 when the id was not ours or already answered. */
    public synchronized long onPong(int id, long nowMillis, Settings settings) {
        Long sent = outstanding.remove(id);
        if (sent == null) {
            return -1L;
        }

        long rtt = Math.max(0L, nowMillis - sent);
        if (lastRttMs >= 0) {
            long change = rtt - lastRttMs;
            jitterMs += (Math.abs(change) - jitterMs) / 8.0D;
            if (change > settings.spikeMs()) {
                unstableUntilMillis = Math.max(unstableUntilMillis, nowMillis + settings.holdMs());
            }
        }
        lastRttMs = rtt;
        samples++;
        return rtt;
    }

    public synchronized boolean isStable(long nowMillis, Settings settings) {
        if (nowMillis < unstableUntilMillis || jitterMs > settings.maxJitterMs()) {
            return false;
        }
        for (Map.Entry<Integer, Long> entry : outstanding.entrySet()) {
            // Entries are in send order, so the first one is the oldest unanswered ping.
            if (nowMillis - entry.getValue() > settings.stallMs()) {
                unstableUntilMillis = nowMillis + settings.holdMs();
                return false;
            }
            break;
        }
        return true;
    }

    public synchronized double getJitterMs() {
        return jitterMs;
    }

    public synchronized long getLastRttMs() {
        return lastRttMs;
    }

    public synchronized int getSamples() {
        return samples;
    }
}
