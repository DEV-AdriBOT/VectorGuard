package dev.vectorguard.check.world;

/**
 * A use-item-on-block packet: the block clicked, the face clicked (as a unit offset) and the cursor
 * position on that block, relative to its corner.
 */
public record BlockPlacement(int x, int y, int z, int faceX, int faceY, int faceZ,
                             float cursorX, float cursorY, float cursorZ, boolean mainHand) {
}
