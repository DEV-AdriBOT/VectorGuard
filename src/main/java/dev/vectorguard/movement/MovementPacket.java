package dev.vectorguard.movement;

/** One movement-family packet from the client, in arrival order. */
public record MovementPacket(boolean hasPosition, double x, double y, double z,
                             boolean hasRotation, float yaw, float pitch,
                             boolean onGround, long receivedMillis) {
}
