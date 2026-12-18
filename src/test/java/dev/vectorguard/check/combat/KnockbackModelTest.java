package dev.vectorguard.check.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnockbackModelTest {
    private static final double ACCEL = 0.2;
    private static final double MIN_EXPECTED = 0.1;
    private static final double MIN_RATIO = 0.15;

    @Test
    void horizontalTravelAccountsForDragAndOpposingInput() {
        // No input: 0.4 + 0.4*0.546 + ... over 6 ticks
        double free = KnockbackModel.minHorizontalTravel(0.4, 6, 0.0);
        assertEquals(0.4 * (1 - Math.pow(0.546, 6)) / (1 - 0.546), free, 1.0E-9);
        // Full opposing input cancels it after the first tick
        assertEquals(0.2, KnockbackModel.minHorizontalTravel(0.4, 6, ACCEL), 1.0E-9);
        assertEquals(0.0, KnockbackModel.minHorizontalTravel(0.15, 6, ACCEL), 1.0E-9);
    }

    @Test
    void riseFollowsGravity() {
        assertEquals(0.4, KnockbackModel.minRise(0.4, 1), 1.0E-9);
        assertEquals(0.4 + 0.32 * 0.98, KnockbackModel.minRise(0.4, 2), 1.0E-9);
        assertEquals(0.0, KnockbackModel.minRise(-0.1, 6), 1.0E-9);
    }

    @Test
    void playerWhoDoesNotMoveIsFlagged() {
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.0, 0.0, 6, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertTrue(verdict.judged());
        assertTrue(verdict.flag());
    }

    @Test
    void playerWhoTakesFullKnockbackPasses() {
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.85, 1.0, 6, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertTrue(verdict.judged());
        assertFalse(verdict.flag());
    }

    @Test
    void playerPushingAgainstKnockbackPasses() {
        // Holding forward into the attacker: only ~0.2 along the knockback, but still lifted
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.2, 0.9, 6, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertFalse(verdict.flag());
    }

    @Test
    void blockedAxesAreNotJudged() {
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.0, 0.0, 6, true, true, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertFalse(verdict.judged());
        assertFalse(verdict.flag());

        var wallOnly = KnockbackModel.judge(0.4, 0.4, 0.0, 0.9, 6, true, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertTrue(wallOnly.judged());
        assertFalse(wallOnly.flag());
    }

    @Test
    void weakKnockbackIsNotJudged() {
        // Knockback resistance shrinks the packet; travel this small cannot be told from input
        var verdict = KnockbackModel.judge(0.12, 0.05, 0.0, 0.0, 6, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertFalse(verdict.judged());
    }

    @Test
    void noObservedClientTicksMeansNoVerdict() {
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.0, 0.0, 0, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertFalse(verdict.judged());
        assertFalse(verdict.flag());
    }

    @Test
    void expectationScalesWithObservedTicks() {
        // One idle position reminder after the ack: only the first tick is expected
        var verdict = KnockbackModel.judge(0.4, 0.4, 0.25, 0.4, 1, false, false, ACCEL, MIN_EXPECTED, MIN_RATIO);
        assertEquals(0.2, verdict.expectedHorizontal(), 1.0E-9);
        assertFalse(verdict.flag());
    }
}
