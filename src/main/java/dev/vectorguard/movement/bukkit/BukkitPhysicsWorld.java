package dev.vectorguard.movement.bukkit;

import dev.vectorguard.movement.physics.BlockKind;
import dev.vectorguard.movement.physics.BoxList;
import dev.vectorguard.movement.physics.PhysicsWorld;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.BubbleColumn;
import org.bukkit.block.data.type.Scaffolding;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.util.BoundingBox;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * {@link PhysicsWorld} over a Bukkit world. Main thread only.
 *
 * Each distinct block state is classified once and its collision boxes are cached, so after warm-up
 * a lookup is one getBlockData call and a hash lookup. Materials are matched by name so the plugin
 * still loads on servers that lack newer Material constants.
 */
public final class BukkitPhysicsWorld implements PhysicsWorld {

    /** Boxes in block-local coordinates, six values each, with the condition under which each one collides. */
    private record Entry(BlockKind kind, double[] boxes, int[] conditions, boolean positional) {
    }

    private static final double[] NO_BOXES = new double[0];
    private static final int[] NO_CONDITIONS = new int[0];

    /** Blocks the engine does not model: a player touching one is tracked but not judged. */
    private static final Set<String> UNSUPPORTED = Set.of("MOVING_PISTON", "BIG_DRIPLEAF");

    /** Underwater plants hold water like a source block. */
    private static final Set<String> WATER_PLANTS = Set.of("KELP", "KELP_PLANT", "SEAGRASS", "TALL_SEAGRASS");

    /** Collision shape depends on the block's position (random offset). */
    private static final Set<String> POSITIONAL = Set.of("BAMBOO", "POINTED_DRIPSTONE");

    private static final double PIXEL = 1.0D / 16.0D;
    /** Scaffolding: the top and four legs, solid to an entity standing on it. */
    private static final double[] SCAFFOLD_STABLE = {
        0, 14 * PIXEL, 0, 1, 1, 1,
        0, 0, 0, 2 * PIXEL, 1, 2 * PIXEL,
        14 * PIXEL, 0, 0, 1, 1, 2 * PIXEL,
        0, 0, 14 * PIXEL, 2 * PIXEL, 1, 1,
        14 * PIXEL, 0, 14 * PIXEL, 1, 1, 1
    };

    private static final Map<BlockData, Entry> CACHE = new HashMap<>();

    private World world;
    private int lastX;
    private int lastY;
    private int lastZ;
    private Entry lastEntry;

    public BukkitPhysicsWorld bind(World world) {
        this.world = world;
        lastEntry = null;
        return this;
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4);
    }

    @Override
    public BlockKind kindAt(int x, int y, int z) {
        return entry(x, y, z).kind();
    }

    @Override
    public void addCollisionBoxes(int x, int y, int z, BoxList out) {
        Entry entry = entry(x, y, z);
        double[] boxes = entry.positional() ? localBoxes(world.getBlockAt(x, y, z).getCollisionShape().getBoundingBoxes()) : entry.boxes();
        for (int i = 0, b = 0; i < boxes.length; i += 6, b++) {
            int condition = b < entry.conditions().length ? entry.conditions()[b] : BoxList.ALWAYS;
            out.add(x, y, z, x + boxes[i], y + boxes[i + 1], z + boxes[i + 2], x + boxes[i + 3], y + boxes[i + 4], z + boxes[i + 5],
                condition);
        }
    }

    @Override
    public boolean isClimbable(int x, int y, int z) {
        if (kindAt(x, y, z).climbable()) {
            return true;
        }
        if (y <= world.getMinHeight()) {
            return false;
        }
        // An open trapdoor above a ladder facing the same way works as a ladder.
        BlockData data = world.getBlockData(x, y, z);
        if (data instanceof TrapDoor trapDoor && trapDoor.isOpen()) {
            BlockData below = world.getBlockData(x, y - 1, z);
            if (below.getMaterial() == Material.LADDER && below instanceof Directional ladder) {
                return ladder.getFacing() == trapDoor.getFacing();
            }
        }
        return false;
    }

    private Entry entry(int x, int y, int z) {
        if (lastEntry != null && x == lastX && y == lastY && z == lastZ) {
            return lastEntry;
        }
        Entry entry;
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            entry = new Entry(BlockKind.AIR, NO_BOXES, NO_CONDITIONS, false);
        } else {
            BlockData data = world.getBlockData(x, y, z);
            entry = CACHE.get(data);
            if (entry == null) {
                entry = classify(data, x, y, z);
                if (!entry.positional()) {
                    CACHE.put(data, entry);
                }
            }
        }
        lastX = x;
        lastY = y;
        lastZ = z;
        lastEntry = entry;
        return entry;
    }

    private Entry classify(BlockData data, int x, int y, int z) {
        Material material = data.getMaterial();
        String name = material.name();
        if (material.isAir()) {
            return new Entry(BlockKind.AIR, NO_BOXES, NO_CONDITIONS, false);
        }
        boolean positional = POSITIONAL.contains(name);
        double[] boxes = localBoxes(world.getBlockAt(x, y, z).getCollisionShape().getBoundingBoxes());
        int[] conditions = NO_CONDITIONS;

        float friction = switch (name) {
            case "ICE", "PACKED_ICE", "FROSTED_ICE" -> 0.98F;
            case "BLUE_ICE" -> 0.989F;
            case "SLIME_BLOCK" -> 0.8F;
            default -> 0.6F;
        };
        float speedFactor = name.equals("SOUL_SAND") || name.equals("HONEY_BLOCK") ? 0.4F : 1.0F;
        float jumpFactor = name.equals("HONEY_BLOCK") ? 0.5F : 1.0F;
        BlockKind.Bounce bounce = name.equals("SLIME_BLOCK") ? BlockKind.Bounce.SLIME
            : name.endsWith("_BED") ? BlockKind.Bounce.BED : BlockKind.Bounce.NONE;

        BlockKind kind = new BlockKind(friction, speedFactor, jumpFactor, bounce,
            Tag.CLIMBABLE.isTagged(material),
            Tag.FENCES.isTagged(material),
            Tag.WALLS.isTagged(material) || Tag.FENCE_GATES.isTagged(material),
            // Opening shulker boxes push entities next to them.
            UNSUPPORTED.contains(name) || name.endsWith("SHULKER_BOX"));
        kind = kind.withMotion(material.isSolid(), sturdySides(data));

        // Fluids
        if (name.equals("WATER") || name.equals("LAVA")) {
            int level = data instanceof Levelled levelled ? levelled.getLevel() : 0;
            boolean falling = level >= 8;
            int amount = level == 0 || falling ? 8 : 8 - level;
            BlockKind.Fluid fluid = name.equals("WATER") ? BlockKind.Fluid.WATER : BlockKind.Fluid.LAVA;
            kind = kind.withFluid(fluid, amount, falling);
            if (fluid == BlockKind.Fluid.WATER) {
                kind = kind.withSpecial(BlockKind.Special.WATER);
            }
        } else if (name.equals("BUBBLE_COLUMN")) {
            kind = kind.withFluid(BlockKind.Fluid.WATER, 8, false)
                .withBubble(data instanceof BubbleColumn column && column.isDrag() ? BlockKind.Bubble.DOWN : BlockKind.Bubble.UP);
        } else if (WATER_PLANTS.contains(name) || data instanceof Waterlogged waterlogged && waterlogged.isWaterlogged()) {
            kind = kind.withFluid(BlockKind.Fluid.WATER, 8, false);
        }

        // Blocks that slow from inside, and entity-dependent shapes
        switch (name) {
            case "COBWEB" -> kind = kind.withStuck(BlockKind.Stuck.COBWEB);
            case "SWEET_BERRY_BUSH" -> kind = kind.withStuck(BlockKind.Stuck.BERRY_BUSH);
            case "HONEY_BLOCK" -> kind = kind.withSpecial(BlockKind.Special.HONEY);
            case "POWDER_SNOW" -> {
                kind = kind.withStuck(BlockKind.Stuck.POWDER_SNOW);
                boxes = new double[] {0, 0, 0, 1, 1, 1, 0, 0, 0, 1, (double) 0.9F, 1};
                conditions = new int[] {BoxList.POWDER_WALKABLE, BoxList.POWDER_FALLING};
            }
            case "SCAFFOLDING" -> {
                kind = kind.withSpecial(BlockKind.Special.SCAFFOLDING);
                boolean hangingBottom = data instanceof Scaffolding scaffolding && scaffolding.getDistance() != 0 && scaffolding.isBottom();
                int count = SCAFFOLD_STABLE.length / 6 + (hangingBottom ? 1 : 0);
                boxes = new double[count * 6];
                conditions = new int[count];
                System.arraycopy(SCAFFOLD_STABLE, 0, boxes, 0, SCAFFOLD_STABLE.length);
                java.util.Arrays.fill(conditions, BoxList.SCAFFOLD_TOP);
                if (hangingBottom) {
                    System.arraycopy(new double[] {0, 0, 0, 1, 2 * PIXEL, 1}, 0, boxes, SCAFFOLD_STABLE.length, 6);
                    conditions[count - 1] = BoxList.SCAFFOLD_BOTTOM;
                }
            }
            default -> {
            }
        }
        return new Entry(kind, boxes, conditions, positional);
    }

    private static int sturdySides(BlockData data) {
        try {
            int sides = 0;
            if (data.isFaceSturdy(BlockFace.NORTH, BlockSupport.FULL)) sides |= BlockKind.NORTH;
            if (data.isFaceSturdy(BlockFace.SOUTH, BlockSupport.FULL)) sides |= BlockKind.SOUTH;
            if (data.isFaceSturdy(BlockFace.WEST, BlockSupport.FULL)) sides |= BlockKind.WEST;
            if (data.isFaceSturdy(BlockFace.EAST, BlockSupport.FULL)) sides |= BlockKind.EAST;
            return sides;
        } catch (Throwable unsupportedApi) {
            return data.getMaterial().isOccluding() ? 15 : 0;
        }
    }

    private static double[] localBoxes(Collection<BoundingBox> boxes) {
        if (boxes.isEmpty()) {
            return NO_BOXES;
        }
        double[] out = new double[boxes.size() * 6];
        int i = 0;
        for (BoundingBox box : boxes) {
            out[i++] = box.getMinX();
            out[i++] = box.getMinY();
            out[i++] = box.getMinZ();
            out[i++] = box.getMaxX();
            out[i++] = box.getMaxY();
            out[i++] = box.getMaxZ();
        }
        return out;
    }

    /** Drops cached shapes, e.g. after a reload with a different server version's data. */
    public static void clearCache() {
        CACHE.clear();
    }
}
