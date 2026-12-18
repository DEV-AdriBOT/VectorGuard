package dev.vectorguard.movement.physics;

import java.util.HashMap;
import java.util.Map;

/** In-memory world for physics tests: everything unset is air. */
public class TestWorld implements PhysicsWorld {
    public record Block(BlockKind kind, double[][] boxes) {
    }

    public static final double[][] FULL = {{0, 0, 0, 1, 1, 1}};
    public static final double[][] BOTTOM_SLAB = {{0, 0, 0, 1, 0.5, 1}};
    public static final double[][] SOUL_SAND_SHAPE = {{0, 0, 0, 1, 0.875, 1}};
    public static final double[][] NONE = {};

    private final Map<Long, Block> blocks = new HashMap<>();

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    public TestWorld set(int x, int y, int z, BlockKind kind, double[][] boxes) {
        blocks.put(key(x, y, z), new Block(kind, boxes));
        return this;
    }

    public TestWorld solid(int x, int y, int z) {
        return set(x, y, z, BlockKind.DEFAULT, FULL);
    }

    /** A floor of full blocks at y-level {@code y} spanning [min, max] on x and z. */
    public TestWorld floor(int y, int min, int max, BlockKind kind) {
        for (int x = min; x <= max; x++) {
            for (int z = min; z <= max; z++) {
                set(x, y, z, kind, FULL);
            }
        }
        return this;
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return true;
    }

    @Override
    public BlockKind kindAt(int x, int y, int z) {
        Block block = blocks.get(key(x, y, z));
        return block == null ? BlockKind.AIR : block.kind();
    }

    @Override
    public void addCollisionBoxes(int x, int y, int z, BoxList out) {
        Block block = blocks.get(key(x, y, z));
        if (block == null) {
            return;
        }
        for (double[] b : block.boxes()) {
            out.add(x, y, z, x + b[0], y + b[1], z + b[2], x + b[3], y + b[4], z + b[5]);
        }
    }

    @Override
    public boolean isClimbable(int x, int y, int z) {
        return kindAt(x, y, z).climbable();
    }
}
