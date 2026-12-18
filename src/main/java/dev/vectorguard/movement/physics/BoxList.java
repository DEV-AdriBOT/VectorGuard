package dev.vectorguard.movement.physics;

import java.util.Arrays;

/**
 * Collision boxes in world coordinates, stored flat so the hot collision loops allocate nothing.
 * Boxes that came from the same block share a shape index, because the game treats a block's
 * boxes as one shape (step-up heights are collected per shape).
 */
public final class BoxList {
    /** Box present for every entity. */
    public static final int ALWAYS = 0;
    /** Scaffolding top: solid for an entity standing above it that is not sneaking down. */
    public static final int SCAFFOLD_TOP = 1;
    /** Scaffolding bottom slab of a hanging piece: solid for an entity above the block's base. */
    public static final int SCAFFOLD_BOTTOM = 2;
    /** Powder snow: solid for an entity with leather boots above it that is not sneaking down. */
    public static final int POWDER_WALKABLE = 3;
    /** Powder snow catches an entity falling more than 2.5 blocks. */
    public static final int POWDER_FALLING = 4;

    private double[] coords = new double[6 * 64];
    private int[] condition = new int[64];
    private boolean[] inactive = new boolean[64];
    private boolean conditional;
    private int[] shape = new int[64];
    private int[] blockX = new int[64];
    private int[] blockY = new int[64];
    private int[] blockZ = new int[64];
    private int size;
    private int shapes;

    public void clear() {
        size = 0;
        shapes = 0;
        conditional = false;
    }

    public int size() {
        return size;
    }

    /** Starts a new shape for the block at the given position; following {@link #add} calls belong to it. */
    public void beginShape() {
        shapes++;
    }

    public void add(int bx, int by, int bz, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        add(bx, by, bz, minX, minY, minZ, maxX, maxY, maxZ, ALWAYS);
    }

    public void add(int bx, int by, int bz, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                    int when) {
        if (size == shape.length) {
            int capacity = size * 2;
            condition = Arrays.copyOf(condition, capacity);
            inactive = Arrays.copyOf(inactive, capacity);
            coords = Arrays.copyOf(coords, capacity * 6);
            shape = Arrays.copyOf(shape, capacity);
            blockX = Arrays.copyOf(blockX, capacity);
            blockY = Arrays.copyOf(blockY, capacity);
            blockZ = Arrays.copyOf(blockZ, capacity);
        }
        int o = size * 6;
        coords[o] = minX;
        coords[o + 1] = minY;
        coords[o + 2] = minZ;
        coords[o + 3] = maxX;
        coords[o + 4] = maxY;
        coords[o + 5] = maxZ;
        shape[size] = shapes;
        condition[size] = when;
        inactive[size] = false;
        conditional |= when != ALWAYS;
        blockX[size] = bx;
        blockY[size] = by;
        blockZ[size] = bz;
        size++;
    }

    /** Copies box {@code index} of {@code other} into this list, keeping its shape grouping. */
    public void copyFrom(BoxList other, int index) {
        int o = index * 6;
        add(other.blockX[index], other.blockY[index], other.blockZ[index],
            other.coords[o], other.coords[o + 1], other.coords[o + 2],
            other.coords[o + 3], other.coords[o + 4], other.coords[o + 5], other.condition[index]);
        shape[size - 1] = other.shape[index];
        inactive[size - 1] = other.inactive[index];
    }

    public double minX(int i) { return coords[i * 6]; }
    public double minY(int i) { return coords[i * 6 + 1]; }
    public double minZ(int i) { return coords[i * 6 + 2]; }
    public double maxX(int i) { return coords[i * 6 + 3]; }
    public double maxY(int i) { return coords[i * 6 + 4]; }
    public double maxZ(int i) { return coords[i * 6 + 5]; }
    public int shape(int i) { return shape[i]; }
    public int blockX(int i) { return blockX[i]; }
    public int blockY(int i) { return blockY[i]; }
    public int blockZ(int i) { return blockZ[i]; }

    /**
     * Turns the entity-dependent shapes (scaffolding, powder snow) on or off for an entity whose feet are
     * at {@code entityBottom}, as the game's collision context does at the start of a move.
     */
    public void applyContext(double entityBottom, boolean descending, boolean leatherBoots, double fallDistance) {
        if (!conditional) {
            return;
        }
        for (int i = 0; i < size; i++) {
            int y = blockY[i];
            inactive[i] = switch (condition[i]) {
                case SCAFFOLD_TOP -> !(entityBottom > y + 1.0D - (double) 1.0E-5F) || descending;
                case SCAFFOLD_BOTTOM -> !(entityBottom > y - (double) 1.0E-5F)
                    || entityBottom > y + 1.0D - (double) 1.0E-5F && !descending;
                case POWDER_WALKABLE -> fallDistance > 2.5D || !leatherBoots
                    || !(entityBottom > y + 1.0D - (double) 1.0E-5F) || descending;
                case POWDER_FALLING -> !(fallDistance > 2.5D);
                default -> false;
            };
        }
    }

    public boolean active(int i) {
        return !inactive[i];
    }

    /** Strict overlap with positive volume, as the game's AABB.intersects. Inactive shapes never intersect. */
    public boolean intersects(int i, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int o = i * 6;
        return !inactive[i] && coords[o] < maxX && coords[o + 3] > minX
            && coords[o + 1] < maxY && coords[o + 4] > minY
            && coords[o + 2] < maxZ && coords[o + 5] > minZ;
    }

    public boolean anyIntersects(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        for (int i = 0; i < size; i++) {
            if (intersects(i, minX, minY, minZ, maxX, maxY, maxZ)) {
                return true;
            }
        }
        return false;
    }
}
