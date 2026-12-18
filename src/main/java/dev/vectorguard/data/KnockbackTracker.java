package dev.vectorguard.data;

/**
 * Follows one knockback from the server's velocity packet to the client's reaction.
 *
 * Only velocity that follows a melee or projectile hit is tracked; velocity from other plugins,
 * our own setbacks or stale server motion is ignored and cancels any measurement in progress.
 * A ping is sent right behind the velocity packet; displacement is only measured once the client
 * has answered it, so a client that has not received the knockback yet is never judged.
 */
public final class KnockbackTracker {
    public enum Phase { IDLE, AWAITING_ACK, MEASURING }

    /** Displacement observed for one knockback, ready to be judged. */
    public record Measurement(double kbX, double kbY, double kbZ,
                              double startX, double startY, double startZ,
                              double travelled, double rise, int ticks, long ackDelayTicks) {
        public double kbHorizontal() {
            return Math.sqrt(kbX * kbX + kbZ * kbZ);
        }
    }

    private Phase phase = Phase.IDLE;
    private long lastHitTick = -1L;

    private double kbX;
    private double kbY;
    private double kbZ;
    private int transactionId;
    private long velocityTick;
    private long ackTick;

    private boolean hasClientPosition;
    private double clientX;
    private double clientY;
    private double clientZ;

    // Two start points: when the velocity was sent and when it was acknowledged.
    // The client may apply it a tick before answering the ping, so the larger travel of both counts.
    private double sentX, sentY, sentZ;
    private double ackX, ackY, ackZ;
    private double travelledFromSent, travelledFromAck;
    private double riseFromSent, riseFromAck;
    private int ticksAfterAck;

    public void recordHit(long tick) {
        lastHitTick = tick;
    }

    /**
     * Returns true when the velocity is attributed to a recent hit and is now awaiting the ack.
     * Unattributed velocity changes the player's motion, so it cancels the current measurement.
     */
    public boolean onVelocity(double x, double y, double z, int transactionId, long tick, int maxAttributionTicks) {
        if (lastHitTick < 0 || tick - lastHitTick > maxAttributionTicks || !hasClientPosition) {
            cancel();
            return false;
        }

        lastHitTick = -1L;
        this.kbX = x;
        this.kbY = y;
        this.kbZ = z;
        this.transactionId = transactionId;
        this.velocityTick = tick;
        this.sentX = clientX;
        this.sentY = clientY;
        this.sentZ = clientZ;
        this.travelledFromSent = 0.0;
        this.riseFromSent = 0.0;
        this.phase = Phase.AWAITING_ACK;
        return true;
    }

    public void onPong(int id, long tick) {
        if (phase != Phase.AWAITING_ACK || id != transactionId) {
            return;
        }

        phase = Phase.MEASURING;
        ackTick = tick;
        ackX = clientX;
        ackY = clientY;
        ackZ = clientZ;
        travelledFromAck = 0.0;
        riseFromAck = 0.0;
        ticksAfterAck = 0;
    }

    /** Called for every movement-family packet; each one is one client tick. */
    public void onMovement(boolean hasPosition, double x, double y, double z) {
        if (hasPosition) {
            clientX = x;
            clientY = y;
            clientZ = z;
            hasClientPosition = true;
        }

        if (phase == Phase.IDLE || !hasClientPosition) {
            return;
        }

        double horizontal = Math.sqrt(kbX * kbX + kbZ * kbZ);
        double ux = horizontal > 1.0E-6 ? kbX / horizontal : 0.0;
        double uz = horizontal > 1.0E-6 ? kbZ / horizontal : 0.0;

        travelledFromSent = Math.max(travelledFromSent, (clientX - sentX) * ux + (clientZ - sentZ) * uz);
        riseFromSent = Math.max(riseFromSent, clientY - sentY);

        if (phase == Phase.MEASURING) {
            ticksAfterAck++;
            travelledFromAck = Math.max(travelledFromAck, (clientX - ackX) * ux + (clientZ - ackZ) * uz);
            riseFromAck = Math.max(riseFromAck, clientY - ackY);
        }
    }

    /**
     * Returns a finished measurement or null. A measurement finishes after {@code measureTicks}
     * client ticks, or once the server window has passed and the client has ticked at least once
     * (an idle client only sends a packet every 20 ticks). Stale or unanswered knockbacks are dropped.
     */
    public Measurement poll(long tick, int measureTicks, int ackTimeoutTicks) {
        if (phase == Phase.AWAITING_ACK && tick - velocityTick > ackTimeoutTicks) {
            cancel();
            return null;
        }
        if (phase != Phase.MEASURING) {
            return null;
        }

        boolean enoughTicks = ticksAfterAck >= measureTicks;
        boolean windowPassed = tick - ackTick > measureTicks && ticksAfterAck > 0;
        if (!enoughTicks && !windowPassed) {
            if (tick - ackTick > ackTimeoutTicks) {
                cancel();
            }
            return null;
        }

        Measurement measurement = new Measurement(kbX, kbY, kbZ, ackX, ackY, ackZ,
            Math.max(travelledFromSent, travelledFromAck),
            Math.max(riseFromSent, riseFromAck),
            Math.min(ticksAfterAck, measureTicks),
            ackTick - velocityTick);
        cancel();
        return measurement;
    }

    /** Drops any pending knockback, e.g. after a teleport. */
    public void cancel() {
        phase = Phase.IDLE;
    }

    /** Teleports and world changes also invalidate the last known client position and recent hits. */
    public void reset() {
        cancel();
        lastHitTick = -1L;
        hasClientPosition = false;
    }

    public Phase getPhase() {
        return phase;
    }
}
