package dev.vectorguard.analytics.model;

public record RotationWindowMetrics(
    int sampleCount,
    double meanAbsYawDelta,
    double yawDeltaStdDev,
    double maxAbsYawDelta,
    double maxAbsYawAcceleration,
    double lastAbsYawDelta,
    double meanAbsPitchDelta,
    double pitchDeltaStdDev
) {
}
