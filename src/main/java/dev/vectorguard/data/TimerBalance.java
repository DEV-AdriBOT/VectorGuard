package dev.vectorguard.data;

/**
 * Movement-packet time balance for the Timer check.
 *
 * Every movement packet earns one client tick (50 ms) and the wall clock between packets spends it.
 * A vanilla client stays at or below zero; packets that arrive bunched after jitter only repay the
 * time that was spent while they were delayed. A faster client builds a surplus that keeps growing.
 */
public final class TimerBalance {
    public static final long TICK_MS = 50L;

    /**
     * @param maxBankMs  deficit a client may bank (idle players send fewer packets, so this caps it)
     * @param lagCreditMs largest single packet gap that is credited in full, so a stall followed by a burst nets zero
     * @param toleranceMs surplus that is ignored
     * @param sustainMs   how long the surplus must stay above tolerance before it counts
     */
    public record Settings(long maxBankMs, long lagCreditMs, long toleranceMs, long sustainMs) {
    }

    private static final long UNSET = Long.MIN_VALUE;

    private long balanceMs;
    private long lastPacketMillis = UNSET;
    private long overSinceMillis = UNSET;
    private int packets;

    public void onPacket(long nowMillis, Settings settings) {
        packets++;
        if (lastPacketMillis == UNSET) {
            lastPacketMillis = nowMillis;
            return;
        }

        long gap = Math.max(0L, nowMillis - lastPacketMillis);
        lastPacketMillis = nowMillis;
        balanceMs += TICK_MS - gap;

        // Clamp only on the packet that spent time; the burst after a stall must still repay the credit.
        if (gap > TICK_MS) {
            long floor = Math.max(settings.maxBankMs(), Math.min(gap, settings.lagCreditMs()));
            balanceMs = Math.max(balanceMs, -floor);
        }
    }

    /**
     * Returns the surplus once it has stayed above tolerance for the sustain period, or -1.
     * A returned surplus is consumed, so the same burst cannot be reported twice.
     */
    public long evaluate(long nowMillis, Settings settings) {
        if (balanceMs <= settings.toleranceMs()) {
            overSinceMillis = UNSET;
            return -1L;
        }
        if (overSinceMillis == UNSET) {
            overSinceMillis = nowMillis;
        }
        if (nowMillis - overSinceMillis < settings.sustainMs()) {
            return -1L;
        }

        long surplus = balanceMs;
        balanceMs = 0L;
        overSinceMillis = UNSET;
        return surplus;
    }

    /** Forgets all timing; the next packet only re-anchors the clock. */
    public void reset() {
        balanceMs = 0L;
        lastPacketMillis = UNSET;
        overSinceMillis = UNSET;
    }

    public long getBalanceMs() {
        return balanceMs;
    }

    public int getPackets() {
        return packets;
    }
}
