package dev.vectorguard.punish;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoggingPolicyTest {
    @Test
    void defaultLogsOnlyFromTheAlertThreshold() {
        LoggingPolicy policy = new LoggingPolicy(false, true, true);
        assertFalse(policy.shouldLogFlag(1.0, 2.5));
        assertTrue(policy.shouldLogFlag(2.5, 2.5));
        assertTrue(policy.shouldLogFlag(7.0, 2.5));
    }

    @Test
    void allFlagsOverridesTheThreshold() {
        assertTrue(new LoggingPolicy(true, false, true).shouldLogFlag(0.1, 2.5));
    }

    @Test
    void bothOffLogsNothing() {
        assertFalse(new LoggingPolicy(false, false, true).shouldLogFlag(50.0, 2.5));
    }
}
