package dev.vectorguard.movement.physics;

/**
 * The blocks around a player, read from the world once per movement packet and shared by every
 * candidate simulation of that packet. This is the main speed-up over querying the world per
 * candidate: one read of a few dozen blocks, then dozens of simulations against flat arrays.
 *
 * Lookups outside the region fall through to the world.
 */
public final class Region {
    private final BoxList boxes = new BoxList();
    private PhysicsWorld world;
    private int originX;
    private int originY;
    private int originZ;
    private int sizeX;
    private int sizeY;
    private int sizeZ;
    private BlockKind[] kinds = new BlockKind[0];
    private byte[] climbable = new byte[0];
    private boolean loaded;
    private boolean unsupported;

    /**
     * Reads every block whose cell overlaps the given box, plus one block of margin on each side:
     * fences and walls reach 0.5 into the block above them, which the game also accounts for.
     */
    public void load(PhysicsWorld world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.world = world;
        boxes.clear();
        originX = MathHelper.floor(minX) - 1;
        originY = MathHelper.floor(minY) - 1;
        originZ = MathHelper.floor(minZ) - 1;
        sizeX = MathHelper.floor(maxX) + 1 - originX + 1;
        sizeY = MathHelper.floor(maxY) + 1 - originY + 1;
        sizeZ = MathHelper.floor(maxZ) + 1 - originZ + 1;
        int cells = sizeX * sizeY * sizeZ;
        if (kinds.length < cells) {
            kinds = new BlockKind[cells];
            climbable = new byte[cells];
        }

        loaded = true;
        unsupported = false;
        for (int x = originX; x < originX + sizeX; x++) {
            for (int z = originZ; z < originZ + sizeZ; z++) {
                if (!world.isLoaded(x, z)) {
                    loaded = false;
                    return;
                }
                for (int y = originY; y < originY + sizeY; y++) {
                    int index = index(x, y, z);
                    BlockKind kind = world.kindAt(x, y, z);
                    kinds[index] = kind;
                    climbable[index] = 0;
                    boxes.beginShape();
                    world.addCollisionBoxes(x, y, z, boxes);
                }
            }
        }
    }

    private int index(int x, int y, int z) {
        return ((x - originX) * sizeZ + (z - originZ)) * sizeY + (y - originY);
    }

    private boolean contains(int x, int y, int z) {
        return x >= originX && x < originX + sizeX
            && y >= originY && y < originY + sizeY
            && z >= originZ && z < originZ + sizeZ;
    }

    public BoxList boxes() {
        return boxes;
    }

    public boolean isLoaded() {
        return loaded;
    }

    public BlockKind kindAt(int x, int y, int z) {
        if (contains(x, y, z)) {
            return kinds[index(x, y, z)];
        }
        return world.kindAt(x, y, z);
    }

    public boolean isClimbable(int x, int y, int z) {
        if (!contains(x, y, z)) {
            return world.isClimbable(x, y, z);
        }
        int index = index(x, y, z);
        if (climbable[index] == 0) {
            climbable[index] = (byte) (world.isClimbable(x, y, z) ? 2 : 1);
        }
        return climbable[index] == 2;
    }

    /** True when any block overlapping the box is one the engine does not model. Cached per region for the common call. */
    public boolean touchesUnsupported(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int x0 = MathHelper.floor(minX);
        int y0 = MathHelper.floor(minY);
        int z0 = MathHelper.floor(minZ);
        int x1 = MathHelper.floor(maxX);
        int y1 = MathHelper.floor(maxY);
        int z1 = MathHelper.floor(maxZ);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    if (kindAt(x, y, z).unsupported()) {
                        unsupported = true;
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public boolean sawUnsupported() {
        return unsupported;
    }
}
