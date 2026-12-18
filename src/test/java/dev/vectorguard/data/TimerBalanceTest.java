package dev.vectorguard.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimerBalanceTest {
    private static final TimerBalance.Settings SETTINGS = new TimerBalance.Settings(1000L, 3000L, 200L, 2000L);

    /** Sends packets at the given interval and evaluates every tick; returns the first flagged surplus or -1. */
    private static long run(TimerBalance balance, long startMillis, double intervalMs, int packets) {
        double time = startMillis;
        long result = -1L;
        for (int i = 0; i < packets && result < 0; i++) {
            balance.onPacket((long) time, SETTINGS);
            result = balance.evaluate((long) time, SETTINGS);
            time += intervalMs;
        }
        return result;
    }

    @Test
    void vanillaRateNeverFlags() {
        assertEquals(-1L, run(new TimerBalance(), 0L, 50.0, 2000));
    }

    @Test
    void jitterBurstRepaysTheDelayInsteadOfFlagging() {
        TimerBalance balance = new TimerBalance();
        long t = 0;
        for (int i = 0; i < 100; i++, t += 50) balance.onPacket(t, SETTINGS);
        // 800 ms with nothing, then the 16 delayed packets arrive within a few ms
        t += 800;
        for (int i = 0; i < 16; i++) balance.onPacket(t + i, SETTINGS);
        assertTrue(balance.getBalanceMs() <= 50L, "balance=" + balance.getBalanceMs());
        for (int i = 0; i < 200; i++) {
            t += 50;
            balance.onPacket(t, SETTINGS);
            assertEquals(-1L, balance.evaluate(t, SETTINGS));
        }
    }

    @Test
    void longStallBeyondTheBankIsCreditedUpToLagCredit() {
        TimerBalance balance = new TimerBalance();
        balance.onPacket(0L, SETTINGS);
        balance.onPacket(2500L, SETTINGS);
        for (int i = 1; i <= 49; i++) balance.onPacket(2500L + i, SETTINGS);
        assertTrue(balance.getBalanceMs() <= 100L, "balance=" + balance.getBalanceMs());
    }

    @Test
    void sustainedFastClientFlags() {
        // 1.2x timer: one packet every ~41.7 ms
        long surplus = run(new TimerBalance(), 0L, 50.0 / 1.2, 2000);
        assertTrue(surplus > SETTINGS.toleranceMs(), "surplus=" + surplus);
    }

    @Test
    void shortBurstAboveToleranceDoesNotFlagUntilSustained() {
        TimerBalance balance = new TimerBalance();
        balance.onPacket(0L, SETTINGS);
        for (int i = 1; i <= 8; i++) balance.onPacket(i, SETTINGS); // +400 ms surplus at once
        assertEquals(-1L, balance.evaluate(10L, SETTINGS));
        assertEquals(-1L, balance.evaluate(1500L, SETTINGS));
    }

    @Test
    void flaggedSurplusIsConsumed() {
        TimerBalance balance = new TimerBalance();
        balance.onPacket(0L, SETTINGS);
        for (int i = 1; i <= 8; i++) balance.onPacket(i, SETTINGS);
        balance.evaluate(10L, SETTINGS);
        assertTrue(balance.evaluate(2100L, SETTINGS) > 0);
        assertEquals(0L, balance.getBalanceMs());
        assertEquals(-1L, balance.evaluate(5000L, SETTINGS));
    }

    @Test
    void resetReanchorsWithoutCountingTheGap() {
        TimerBalance balance = new TimerBalance();
        balance.onPacket(0L, SETTINGS);
        for (int i = 1; i <= 8; i++) balance.onPacket(i, SETTINGS);
        balance.reset();
        assertEquals(0L, balance.getBalanceMs());
        balance.onPacket(10_000L, SETTINGS);
        assertEquals(0L, balance.getBalanceMs());
    }
}
