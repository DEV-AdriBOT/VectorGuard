package dev.vectorguard.data.model;

public record AttackSample(
    long timestampMillis,
    long tick,
    int entityId,
    boolean fromPacket
) {
}
