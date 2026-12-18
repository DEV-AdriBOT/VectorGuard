package dev.vectorguard.movement.physics;

/**
 * One tick of client input as the physics sees it. Mutable and reused: the tracker fills it for
 * every candidate it tries.
 */
public final class MovementInput {
    /** -1 back, 0 none, 1 forward. */
    public int forward;
    /** -1 right, 0 none, 1 left (the game's leftImpulse). */
    public int strafe;
    public boolean jump;
    public boolean sprint;
    /** Sneak key held this tick: slows input, holds edges and ladders, suppresses slime bounce. */
    public boolean shift;
    /** Crouching pose this tick (1.5 blocks tall); the pose follows the sneak key a tick late. */
    public boolean crouchPose;
    public boolean usingItem;
    /** Lets a jump through even while the 10-tick jump delay runs (the delay is unknown after idle ticks). */
    public boolean ignoreJumpDelay;
    public float yaw;
    public float pitch;
    /** Creative or allowed flight. */
    public boolean flying;
    /** Elytra gliding. */
    public boolean gliding;
    /** Sprint-swimming in water this tick. */
    public boolean swimming;
    /** Lying pose (0.6 tall) from swimming, gliding or crawling; follows the state a tick late. */
    public boolean lyingPose;
    /** Firework rockets boosting the glide this tick. */
    public int rockets;
    /** Bits of {@link Model}. */
    public int model;

    public MovementInput copyFrom(MovementInput other) {
        forward = other.forward;
        strafe = other.strafe;
        jump = other.jump;
        sprint = other.sprint;
        shift = other.shift;
        crouchPose = other.crouchPose;
        usingItem = other.usingItem;
        ignoreJumpDelay = other.ignoreJumpDelay;
        yaw = other.yaw;
        pitch = other.pitch;
        flying = other.flying;
        gliding = other.gliding;
        swimming = other.swimming;
        lyingPose = other.lyingPose;
        rockets = other.rockets;
        model = other.model;
        return this;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(forward > 0 ? "W" : forward < 0 ? "S" : "");
        sb.append(strafe > 0 ? "A" : strafe < 0 ? "D" : "");
        if (sb.length() == 0) sb.append("-");
        if (jump) sb.append("+jump");
        if (sprint) sb.append("+sprint");
        if (shift) sb.append("+sneak");
        if (usingItem) sb.append("+use");
        if (flying) sb.append("+fly");
        if (gliding) sb.append("+glide");
        if (swimming) sb.append("+swim");
        if (rockets > 0) sb.append("+rocket");
        return sb.toString();
    }

    /** Small differences between client versions, learned per player. */
    public static final class Model {
        /** Mth.sin/cos index computed in double precision (newer clients) instead of float. */
        public static final int TRIG_DOUBLE = 1;
        /** Players drop velocity below 0.003 by horizontal length instead of per axis (newer clients). */
        public static final int HORIZONTAL_ZEROING = 2;
        /** Step-up from before 1.21 (three fixed attempts instead of candidate heights). */
        public static final int LEGACY_STEP = 4;
        /** Position sent only after moving 0.03 instead of 2.0E-4 (clients before 1.18.2, e.g. through ViaFabricPlus). */
        public static final int LEGACY_IDLE = 8;
        /** Sneak edge protection from before 1.20.5 (whole box moved down by the step height). */
        public static final int LEGACY_EDGE = 16;
        /** A jump sets vertical velocity instead of keeping a larger upward one (before 1.20.5). */
        public static final int LEGACY_JUMP = 32;
        /** Every bit the tracker may learn. */
        public static final int[] LEARNABLE = {TRIG_DOUBLE, HORIZONTAL_ZEROING, LEGACY_STEP, LEGACY_IDLE, LEGACY_EDGE, LEGACY_JUMP};

        private Model() {
        }
    }
}
