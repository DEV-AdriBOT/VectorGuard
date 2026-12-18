package dev.vectorguard.movement.physics;

/** Block access for the engine. The Bukkit implementation runs on the main thread; tests use an in-memory one. */
public interface PhysicsWorld {

    /** False when the chunk holding this column is not loaded; the player is then not judged. */
    boolean isLoaded(int x, int z);

    BlockKind kindAt(int x, int y, int z);

    /**
     * Adds the block's collision boxes in world coordinates to {@code out}, as one shape
     * (call {@link BoxList#beginShape()} first). Adds nothing for blocks without collision.
     */
    void addCollisionBoxes(int x, int y, int z, BoxList out);

    /** Climbable tag, plus an open trapdoor above a ladder facing the same way. */
    boolean isClimbable(int x, int y, int z);
}
