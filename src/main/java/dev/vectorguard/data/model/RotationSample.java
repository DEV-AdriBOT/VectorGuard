package dev.vectorguard.data.model;

public record RotationSample(
    long timestampMillis,
    long tick,
    float yaw,
    float pitch,
    float deltaYaw,
    float deltaPitch,
    float yawAcceleration,
    float pitchAcceleration
) {
}
