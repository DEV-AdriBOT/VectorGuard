package dev.vectorguard.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LatencyTrackerTest {
    private static final LatencyTracker.Settings SETTINGS = new LatencyTracker.Settings(50.0, 150L, 1500L, 3000L);

    /** One probe per second with the given round trips; returns the time after the last pong. */
    private static long probe(LatencyTracker tracker, long start, long... rtts) {
        long t = start;
        int id = 1;
        for (long rtt : rtts) {
            tracker.onSent(id, t);
            tracker.onPong(id, t + rtt, SETTINGS);
            id++;
            t += 1000;
        }
        return t;
    }

    @Test
    void steadyHighPingIsStable() {
        LatencyTracker tracker = new LatencyTracker();
        long t = probe(tracker, 0, 250, 255, 248, 252, 251, 249);
        assertTrue(tracker.isStable(t, SETTINGS));
        assertTrue(tracker.getJitterMs() < 10);
    }

    @Test
    void swingingRoundTripsAreUnstable() {
        LatencyTracker tracker = new LatencyTracker();
        long t = probe(tracker, 0, 40, 160, 30, 170, 50, 180, 40, 160, 30, 170);
        assertFalse(tracker.isStable(t, SETTINGS));
    }

    @Test
    void spikeHoldsThenRecovers() {
        LatencyTracker tracker = new LatencyTracker();
        long t = probe(tracker, 0, 40, 40, 400);
        assertFalse(tracker.isStable(t - 1000 + 400, SETTINGS));
        t = probe(tracker, t, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40, 40);
        assertTrue(tracker.isStable(t, SETTINGS), "jitter=" + tracker.getJitterMs());
    }

    @Test
    void unansweredPingMeansStalled() {
        LatencyTracker tracker = new LatencyTracker();
        tracker.onSent(1, 0);
        assertTrue(tracker.isStable(1000, SETTINGS));
        assertFalse(tracker.isStable(1600, SETTINGS));
        // A late answer does not clear the hold at once
        tracker.onPong(1, 1700, SETTINGS);
        assertFalse(tracker.isStable(1800, SETTINGS));
        assertTrue(tracker.isStable(1600 + 3000, SETTINGS));
    }

    @Test
    void unknownOrRepeatedPongIsIgnored() {
        LatencyTracker tracker = new LatencyTracker();
        assertEquals(-1L, tracker.onPong(99, 10, SETTINGS));
        tracker.onSent(1, 0);
        assertEquals(30L, tracker.onPong(1, 30, SETTINGS));
        assertEquals(-1L, tracker.onPong(1, 40, SETTINGS));
        assertEquals(1, tracker.getSamples());
    }
}
