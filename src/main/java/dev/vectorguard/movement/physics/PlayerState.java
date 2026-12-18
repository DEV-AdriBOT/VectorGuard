package dev.vectorguard.movement.physics;

/** The client's movement state between ticks: what the game keeps on the player entity. */
public final class PlayerState {
    public double x;
    public double y;
    public double z;
    public double vx;
    public double vy;
    public double vz;
    public boolean onGround;
    public boolean horizontalCollision;
    public boolean verticalCollision;
    public double fallDistance;
    /** Fall distance the player landed with this tick (what vanilla turns into fall damage), else 0. */
    public double landedFallDistance;
    public int noJumpDelay;

    /** mainSupportingBlockPos: the block the player stands on, used for friction and block effects. */
    public boolean hasSupport;
    public int supportX;
    public int supportY;
    public int supportZ;
    public boolean onGroundNoBlocks;

    /** Ground friction times 0.91 used in the last tick, for velocity correction during resync. */
    public float lastFrictionMultiplier = 0.91F;

    // Fluids, updated at the start of each tick (Entity.baseTick)
    public boolean inWater;
    public boolean inLava;
    public double waterHeight;
    public double lavaHeight;
    /** Feet were in powder snow at the end of the last tick (lets leather boots climb it). */
    public boolean inPowderSnow;

    /** Slowdown from a cobweb, berry bush or powder snow touched last tick, applied to the next move (0 = none). */
    public double stuckX;
    public double stuckY;
    public double stuckZ;

    public PlayerState copyFrom(PlayerState o) {
        x = o.x;
        y = o.y;
        z = o.z;
        vx = o.vx;
        vy = o.vy;
        vz = o.vz;
        onGround = o.onGround;
        horizontalCollision = o.horizontalCollision;
        verticalCollision = o.verticalCollision;
        fallDistance = o.fallDistance;
        landedFallDistance = o.landedFallDistance;
        noJumpDelay = o.noJumpDelay;
        hasSupport = o.hasSupport;
        supportX = o.supportX;
        supportY = o.supportY;
        supportZ = o.supportZ;
        onGroundNoBlocks = o.onGroundNoBlocks;
        lastFrictionMultiplier = o.lastFrictionMultiplier;
        inWater = o.inWater;
        inLava = o.inLava;
        waterHeight = o.waterHeight;
        lavaHeight = o.lavaHeight;
        inPowderSnow = o.inPowderSnow;
        stuckX = o.stuckX;
        stuckY = o.stuckY;
        stuckZ = o.stuckZ;
        return this;
    }
}
