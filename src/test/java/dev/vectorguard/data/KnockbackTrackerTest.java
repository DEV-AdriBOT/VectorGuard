package dev.vectorguard.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnockbackTrackerTest {
    private static final int TX = 0x56470001;

    private static KnockbackTracker standingAtOrigin() {
        KnockbackTracker tracker = new KnockbackTracker();
        tracker.onMovement(true, 0.0, 64.0, 0.0);
        return tracker;
    }

    @Test
    void velocityWithoutARecentHitIsIgnored() {
        KnockbackTracker tracker = standingAtOrigin();
        assertFalse(tracker.onVelocity(0.4, 0.4, 0.0, TX, 100, 2));
        tracker.recordHit(90);
        assertFalse(tracker.onVelocity(0.4, 0.4, 0.0, TX, 100, 2));
        assertEquals(KnockbackTracker.Phase.IDLE, tracker.getPhase());
    }

    @Test
    void nothingIsMeasuredUntilTheClientAcknowledges() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        assertTrue(tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2));
        for (long tick = 102; tick < 130; tick++) {
            assertNull(tracker.poll(tick, 6, 40));
        }
        // A frozen client that never answers is dropped, never judged
        assertNull(tracker.poll(142, 6, 40));
        assertEquals(KnockbackTracker.Phase.IDLE, tracker.getPhase());
    }

    @Test
    void measuresTravelAlongTheKnockbackAfterTheAck() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2);
        tracker.onPong(TX, 103);
        double x = 0.0;
        double v = 0.4;
        for (int i = 0; i < 6; i++) {
            x += v;
            v *= 0.546;
            tracker.onMovement(true, x, 64.2, 0.0);
        }
        KnockbackTracker.Measurement m = tracker.poll(104, 6, 40);
        assertNotNull(m);
        assertEquals(x, m.travelled(), 1.0E-9);
        assertEquals(0.2, m.rise(), 1.0E-9);
        assertEquals(6, m.ticks());
        assertEquals(2, m.ackDelayTicks());
    }

    @Test
    void travelBeforeThePongStillCounts() {
        // The client applied the knockback a tick before it answered the ping
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        tracker.onVelocity(0.0, 0.0, 0.4, TX, 101, 2);
        tracker.onMovement(true, 0.0, 64.0, 0.4);
        tracker.onPong(TX, 102);
        tracker.onMovement(true, 0.0, 64.0, 0.45);
        KnockbackTracker.Measurement m = tracker.poll(110, 6, 40);
        assertNotNull(m);
        assertEquals(0.45, m.travelled(), 1.0E-9);
        assertEquals(1, m.ticks());
    }

    @Test
    void idleClientIsOnlyJudgedAfterItTicked() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2);
        tracker.onPong(TX, 102);
        assertNull(tracker.poll(115, 6, 40));
        tracker.onMovement(false, 0, 0, 0);
        KnockbackTracker.Measurement m = tracker.poll(116, 6, 40);
        assertNotNull(m);
        assertEquals(1, m.ticks());
        assertEquals(0.0, m.travelled(), 1.0E-9);
    }

    @Test
    void foreignVelocityCancelsTheMeasurement() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2);
        // e.g. a setback or another plugin's setVelocity
        assertFalse(tracker.onVelocity(0.0, 0.0, 0.0, TX + 1, 101, 2));
        tracker.onPong(TX, 103);
        assertEquals(KnockbackTracker.Phase.IDLE, tracker.getPhase());
    }

    @Test
    void staleOrForeignPongIsIgnored() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.recordHit(100);
        tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2);
        tracker.onPong(TX + 5, 102);
        assertEquals(KnockbackTracker.Phase.AWAITING_ACK, tracker.getPhase());
    }

    @Test
    void resetForgetsClientPositionSoTheNextKnockbackNeedsANewOne() {
        KnockbackTracker tracker = standingAtOrigin();
        tracker.reset();
        tracker.recordHit(100);
        assertFalse(tracker.onVelocity(0.4, 0.4, 0.0, TX, 101, 2));
    }
}
