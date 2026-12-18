package dev.vectorguard.check.world;

/**
 * Tracks how far a player has dug into one block, the way the server does: the block's break speed
 * for this player (tool, enchantments, effects, on ground, in water) is added once per server tick from
 * the tick digging started. Pure, so it can be tested without a server.
 */
public final class BreakProgress {
    private boolean active;
    private int x;
    private int y;
    private int z;
    private double progress;
    private int ticks;

    /** Digging starts; the server tick it started in is added by the next {@link #tick} (same tick). */
    public void start(int x, int y, int z) {
        this.active = true;
        this.x = x;
        this.y = y;
        this.z = z;
        this.progress = 0.0D;
        this.ticks = 0;
    }

    /** One server tick of digging at the given speed. */
    public void tick(double speed) {
        if (active) {
            progress += speed;
            ticks++;
        }
    }

    public void cancel() {
        active = false;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isAt(int x, int y, int z) {
        return active && this.x == x && this.y == y && this.z == z;
    }

    public int x() { return x; }
    public int y() { return y; }
    public int z() { return z; }

    public double progress() {
        return progress;
    }

    public int ticks() {
        return ticks;
    }

    /**
     * Whether a finish now is too early: progress (with the finishing tick counted, as vanilla does)
     * stays below {@code required} even after crediting {@code leniencyTicks} more ticks at the current speed.
     */
    public boolean finishedTooEarly(double speedNow, double required, int leniencyTicks) {
        // Summing per-tick speeds drifts below an exact 1.0 where vanilla multiplies; allow for it.
        return progress + speedNow * (1 + leniencyTicks) < required - 1.0E-6D;
    }
}
