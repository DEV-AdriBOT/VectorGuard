package dev.vectorguard.check.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DetonationCadenceTest {
    @Test
    void acceptsBoundedGapAndSpreadWithoutReusingTheSample() {
        var cadence = new DetonationCadence(4, 6, 1);
        assertFalse(cadence.record(0));
        assertFalse(cadence.record(5));
        assertFalse(cadence.record(11));
        assertTrue(cadence.record(16));
        assertFalse(cadence.record(21));
        assertFalse(cadence.record(27));
        assertFalse(cadence.record(32));
        assertTrue(cadence.record(37));
    }

    @Test
    void ignoresSameTickAndResetsAfterIdleOrIrregularTiming() {
        var cadence = new DetonationCadence(4, 6, 1);
        assertFalse(cadence.record(100));
        assertFalse(cadence.record(100));
        assertFalse(cadence.record(105));
        assertFalse(cadence.record(130));
        assertFalse(cadence.record(135));
        assertFalse(cadence.record(136));
        assertFalse(cadence.record(141));
        assertFalse(cadence.record(147));
        assertTrue(cadence.record(152));
    }
}
