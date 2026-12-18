package dev.vectorguard.check.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SprintMotionTest {
    @Test
    void angleUsesMinecraftYaw() {
        // yaw 0 faces +Z, yaw 90 faces -X
        assertEquals(0.0, SprintMotion.angleToLook(0.0, 0.28, 0.0F), 1.0E-6);
        assertEquals(180.0, SprintMotion.angleToLook(0.0, -0.28, 0.0F), 1.0E-6);
        assertEquals(0.0, SprintMotion.angleToLook(-0.28, 0.0, 90.0F), 1.0E-6);
        assertEquals(45.0, SprintMotion.angleToLook(0.2, 0.2, 0.0F), 1.0E-6);
    }

    @Test
    void turningMomentumDoesNotCompleteAStreak() {
        var streak = new SprintMotion.Streak();
        // Two ground ticks of leftover momentum after a 180° turn, then forward again
        assertFalse(streak.record(true, true, 5));
        assertFalse(streak.record(true, true, 5));
        assertFalse(streak.record(true, false, 5));
        assertFalse(streak.record(true, true, 5));
    }

    @Test
    void airOrExemptTicksBreakTheStreak() {
        var streak = new SprintMotion.Streak();
        for (int i = 0; i < 4; i++) assertFalse(streak.record(true, true, 5));
        assertFalse(streak.record(false, true, 5)); // jump
        for (int i = 0; i < 4; i++) assertFalse(streak.record(true, true, 5));
    }

    @Test
    void sustainedBackwardsSprintFlagsOncePerStreak() {
        var streak = new SprintMotion.Streak();
        for (int i = 0; i < 4; i++) assertFalse(streak.record(true, true, 5));
        assertTrue(streak.record(true, true, 5));
        assertFalse(streak.record(true, true, 5));
    }
}
