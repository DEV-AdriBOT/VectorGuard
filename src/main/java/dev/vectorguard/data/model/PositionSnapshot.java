package dev.vectorguard.data.model;

/**
 * Snapshot of a player's position at a given server tick, used for
 * interpolation and latency compensation in reach/rotation checks.
 */
public record PositionSnapshot(
    long tick,
    long timestampMillis,
    double x,
    double y,
    double z,
    float yaw,
    float pitch,
    boolean onGround,
    boolean sprinting
) {
}
