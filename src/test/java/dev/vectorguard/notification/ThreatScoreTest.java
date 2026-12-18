package dev.vectorguard.notification;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThreatScoreTest {
    @Test
    void ignoresTinyLevelsAndRewardsSeveralChecks() {
        assertEquals(0.0, AdminNotifier.threatScore(List.of()));
        assertEquals(0.0, AdminNotifier.threatScore(List.of(0.4, 0.5)));
        assertEquals(12.0, AdminNotifier.threatScore(List.of(4.0)));
        // 3 * (4 + 2) + 2 checks * 5
        assertEquals(28.0, AdminNotifier.threatScore(List.of(4.0, 2.0, 0.2)));
    }

    @Test
    void capsAtOneHundred() {
        assertEquals(100.0, AdminNotifier.threatScore(List.of(40.0, 30.0)));
    }
}
