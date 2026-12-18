package dev.vectorguard.movement.physics;

/**
 * The movement-relevant properties of a block state.
 *
 * @param friction     slipperiness (0.6 for most blocks, 0.98 ice, 0.989 blue ice, 0.8 slime)
 * @param speedFactor  horizontal velocity multiplier after a move (0.4 soul sand and honey)
 * @param jumpFactor   jump power multiplier (0.5 honey)
 * @param bounce       what happens when the player lands on it
 * @param climbable    ladders, vines, scaffolding and other blocks in the climbable tag
 * @param fence        in the fences tag (supporting-block rule of getOnPos)
 * @param wallOrGate   a wall or fence gate (supporting-block rule of getOnPos)
 * @param unsupported  the engine does not model this block; a player touching one is not judged
 * @param fluid        fluid in this block (waterlogged blocks, kelp and bubble columns hold water)
 * @param fluidAmount  fluid amount 1-8 (8 for sources and falling fluid); own height is amount / 9
 * @param fluidFalling falling (vertical) fluid
 * @param stuck        slows the player from inside (cobweb, sweet berry bush, powder snow)
 * @param bubble       bubble column direction
 * @param special      block with entity-dependent behaviour (honey sliding, scaffolding collision)
 * @param blocksMotion the block's material blocks motion (fluids flow over blocks that do not)
 * @param sturdySides  faces that are full and sturdy, bits {@link #NORTH}, {@link #SOUTH}, {@link #WEST}, {@link #EAST}
 */
public record BlockKind(float friction, float speedFactor, float jumpFactor, Bounce bounce,
                        boolean climbable, boolean fence, boolean wallOrGate, boolean unsupported,
                        Fluid fluid, int fluidAmount, boolean fluidFalling, Stuck stuck, Bubble bubble,
                        Special special, boolean blocksMotion, int sturdySides) {

    public enum Bounce { NONE, SLIME, BED }

    public enum Fluid { NONE, WATER, LAVA }

    public enum Stuck { NONE, COBWEB, BERRY_BUSH, POWDER_SNOW }

    public enum Bubble { NONE, UP, DOWN }

    /** AIR: air blocks; WATER: the water block itself (not waterlogged blocks or plants). */
    public enum Special { NONE, AIR, WATER, HONEY, SCAFFOLDING }

    public static final int NORTH = 1;
    public static final int SOUTH = 2;
    public static final int WEST = 4;
    public static final int EAST = 8;

    public static final BlockKind DEFAULT = new BlockKind(0.6F, 1.0F, 1.0F, Bounce.NONE, false, false, false, false);
    public static final BlockKind AIR = new BlockKind(0.6F, 1.0F, 1.0F, Bounce.NONE, false, false, false, false,
        Fluid.NONE, 0, false, Stuck.NONE, Bubble.NONE, Special.AIR, false, 0);
    public static final BlockKind UNSUPPORTED = new BlockKind(0.6F, 1.0F, 1.0F, Bounce.NONE, false, false, false, true);

    /** A plain solid or air block with these surface properties. */
    public BlockKind(float friction, float speedFactor, float jumpFactor, Bounce bounce,
                     boolean climbable, boolean fence, boolean wallOrGate, boolean unsupported) {
        this(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            Fluid.NONE, 0, false, Stuck.NONE, Bubble.NONE, Special.NONE, true, 0);
    }

    public static BlockKind friction(float friction) {
        return new BlockKind(friction, 1.0F, 1.0F, Bounce.NONE, false, false, false, false);
    }

    /** Water or lava: a source (amount 8), flowing (1-7) or falling. */
    public static BlockKind fluid(Fluid fluid, int amount, boolean falling) {
        return new BlockKind(0.6F, 1.0F, 1.0F, Bounce.NONE, false, false, false, false,
            fluid, amount, falling, Stuck.NONE, Bubble.NONE, fluid == Fluid.WATER ? Special.WATER : Special.NONE, false, 0);
    }

    public BlockKind withFluid(Fluid fluid, int amount, boolean falling) {
        return new BlockKind(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            fluid, amount, falling, stuck, bubble, special, blocksMotion, sturdySides);
    }

    public BlockKind withStuck(Stuck stuck) {
        return new BlockKind(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            fluid, fluidAmount, fluidFalling, stuck, bubble, special, blocksMotion, sturdySides);
    }

    public BlockKind withBubble(Bubble bubble) {
        return new BlockKind(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            fluid, fluidAmount, fluidFalling, stuck, bubble, special, blocksMotion, sturdySides);
    }

    public BlockKind withSpecial(Special special) {
        return new BlockKind(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            fluid, fluidAmount, fluidFalling, stuck, bubble, special, blocksMotion, sturdySides);
    }

    public BlockKind withMotion(boolean blocksMotion, int sturdySides) {
        return new BlockKind(friction, speedFactor, jumpFactor, bounce, climbable, fence, wallOrGate, unsupported,
            fluid, fluidAmount, fluidFalling, stuck, bubble, special, blocksMotion, sturdySides);
    }

    public boolean hasFluid() {
        return fluid != Fluid.NONE;
    }

    /** FluidState.getOwnHeight. */
    public float ownHeight() {
        return fluid == Fluid.NONE ? 0.0F : fluidAmount / 9.0F;
    }
}
