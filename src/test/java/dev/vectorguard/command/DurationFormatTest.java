package dev.vectorguard.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DurationFormatTest {
    @Test
    void formatsRemainingTimeRoundedUp() {
        assertEquals("0s", VectorGuardCommand.formatDuration(-5));
        assertEquals("1s", VectorGuardCommand.formatDuration(1));
        assertEquals("10m 0s", VectorGuardCommand.formatDuration(600_000));
        assertEquals("1h 30m", VectorGuardCommand.formatDuration(5_400_000));
    }
}
