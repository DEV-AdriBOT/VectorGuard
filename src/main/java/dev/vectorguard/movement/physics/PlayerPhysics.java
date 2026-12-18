package dev.vectorguard.movement.physics;

/**
 * One client tick of player movement, written from vanilla's behaviour (Entity.baseTick,
 * LivingEntity.aiStep and travel, Player.travel, Entity.move and collide) so the server can compute
 * exactly where a legitimate client ends up. Float and double types follow the game's, because the
 * client's rounding decides the last digits of the position it sends.
 *
 * Covers walking, sprinting, sneaking, jumping, collisions with step-up, edges, ladders, slime, beds,
 * ice, soul sand, honey, water and lava (currents, swimming, depth strider, dolphin's grace, jumping
 * out), bubble columns, cobwebs, berry bushes, powder snow, scaffolding, creative flight, elytra with
 * firework boosts, levitation and slow falling.
 *
 * Not modelled (callers skip judging): vehicles, riptide, entity pushing.
 *
 * Not thread-safe: one instance per tracker, reused for every candidate.
 */
public final class PlayerPhysics {
    private static final double EPSILON = 1.0E-7D;

    private final BoxList stepShapes = new BoxList();
    private final float[] stepHeights = new float[32];

    // Results of the collide functions, kept in fields to avoid allocating vectors.
    private double rx;
    private double ry;
    private double rz;
    // getOnPos result
    private int px;
    private int py;
    private int pz;
    // fluid scan result
    private double fluidHeight;
    private boolean fluidTouched;

    /** Simulates one tick, updating {@code s} in place. */
    public void tick(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w) {
        float halfWidth = env.width() / 2.0F;
        float height = env.height(in.crouchPose, in.lyingPose);
        double startX = s.x;
        double startY = s.y;
        double startZ = s.z;
        s.landedFallDistance = 0.0D;

        // Entity.baseTick: fluid state and currents, before the player acts.
        updateFluids(s, in, env, w, halfWidth, height);
        boolean wasInPowderSnow = s.inPowderSnow;
        s.inPowderSnow = false;

        // LocalPlayer.aiStep: creative flight moves up and down with jump and sneak.
        if (in.flying) {
            int direction = (in.shift ? -1 : 0) + (in.jump ? 1 : 0);
            if (direction != 0) {
                s.vy += (double) ((float) direction * env.flySpeed() * 3.0F);
            }
        }

        if (s.noJumpDelay > 0) {
            s.noJumpDelay--;
        }

        // Velocity too small to matter is dropped before anything else happens.
        if ((in.model & MovementInput.Model.HORIZONTAL_ZEROING) != 0) {
            if (s.vx * s.vx + s.vz * s.vz < 9.0E-6D) {
                s.vx = 0.0D;
                s.vz = 0.0D;
            }
        } else {
            if (Math.abs(s.vx) < 0.003D) s.vx = 0.0D;
            if (Math.abs(s.vz) < 0.003D) s.vz = 0.0D;
        }
        if (Math.abs(s.vy) < 0.003D) s.vy = 0.0D;

        // Jumping, swimming up and jumping out of fluids. Flying players are not affected by fluids.
        if (in.jump && !in.flying) {
            double fluid = s.inLava ? s.lavaHeight : s.waterHeight;
            boolean inWater = s.inWater && fluid > 0.0D;
            double threshold = jumpThreshold(env, in);
            if (!inWater || s.onGround && !(fluid > threshold)) {
                if (!s.inLava || s.onGround && !(fluid > threshold)) {
                    if ((s.onGround || inWater && fluid <= threshold) && (s.noJumpDelay == 0 || in.ignoreJumpDelay)) {
                        jumpFromGround(s, in, env, w);
                        s.noJumpDelay = 10;
                    }
                } else {
                    s.vy += 0.04F;
                }
            } else {
                s.vy += 0.04F;
            }
        } else {
            s.noJumpDelay = 0;
        }

        float strafe = in.strafe;
        float forward = in.forward;
        if (in.shift && !in.flying && !in.swimming) {
            float sneak = (float) env.sneakingSpeed();
            strafe *= sneak;
            forward *= sneak;
        }
        if (in.usingItem) {
            strafe *= 0.2F;
            forward *= 0.2F;
        }
        strafe *= 0.98F;
        forward *= 0.98F;

        // Player.travel: sprint-swimming follows the look direction vertically.
        if (in.swimming) {
            double lookY = lookY(in);
            double factor = lookY < -0.2D ? 0.085D : 0.06D;
            boolean fluidAbove = w.kindAt(MathHelper.floor(s.x), MathHelper.floor(s.y + 1.0D - 0.1D), MathHelper.floor(s.z)).hasFluid();
            if (lookY <= 0.0D || in.jump || fluidAbove) {
                s.vy += (lookY - s.vy) * factor;
            }
        }

        if (in.flying) {
            double flightY = s.vy;
            travelInAir(s, in, env, w, strafe, forward, halfWidth, height, wasInPowderSnow);
            s.vy = flightY * 0.6D;
            s.fallDistance = 0.0D;
        } else if (s.inWater || s.inLava) {
            travelInFluid(s, in, env, w, strafe, forward, halfWidth, height);
        } else if (in.gliding && !w.isClimbable(MathHelper.floor(s.x), MathHelper.floor(s.y), MathHelper.floor(s.z))) {
            travelGliding(s, in, env, w, halfWidth, height);
        } else {
            travelInAir(s, in, env, w, strafe, forward, halfWidth, height, wasInPowderSnow);
        }

        applyEffectsFromBlocks(s, env, w, halfWidth, height, startX, startY, startZ);

        // Firework rockets tick after the player and push the gliding player along its look.
        for (int i = 0; i < in.rockets; i++) {
            double[] look = look(in);
            s.vx += look[0] * 0.1D + (look[0] * 1.5D - s.vx) * 0.5D;
            s.vy += look[1] * 0.1D + (look[1] * 1.5D - s.vy) * 0.5D;
            s.vz += look[2] * 0.1D + (look[2] * 1.5D - s.vz) * 0.5D;
        }
    }

    private static double jumpThreshold(PhysicsEnvironment env, MovementInput in) {
        return env.eyeHeight(in.crouchPose, in.lyingPose) < 0.4F ? 0.0D : 0.4D;
    }

    // ---------------------------------------------------------------- travel variants

    private void travelInAir(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w,
                             float strafe, float forward, float halfWidth, float height, boolean wasInPowderSnow) {
        float friction = 1.0F;
        if (s.onGround) {
            onPos(s, 0.500001F, w);
            friction = w.kindAt(px, py, pz).friction();
        }
        float frictionMultiplier = friction * 0.91F;
        s.lastFrictionMultiplier = frictionMultiplier;

        float moveSpeed;
        if (s.onGround) {
            moveSpeed = env.speed(in.sprint) * (0.21600002F / (friction * friction * friction));
        } else if (in.flying) {
            moveSpeed = in.sprint ? env.flySpeed() * 2.0F : env.flySpeed();
        } else {
            moveSpeed = in.sprint ? 0.025999999F : 0.02F;
        }
        moveRelative(s, in, moveSpeed, strafe, forward);
        handleOnClimbable(s, in, w);

        move(s, in, env, w, s.vx, s.vy, s.vz, halfWidth, height);

        if ((s.horizontalCollision || in.jump)
            && (isClimbable(s, w) || wasInPowderSnow && env.leatherBoots())) {
            s.vy = 0.2D;
        }

        double vy = s.vy;
        if (env.levitation() >= 0) {
            vy += (0.05D * (double) (env.levitation() + 1) - s.vy) * 0.2D;
        } else {
            vy -= effectiveGravity(s, env);
        }
        s.vx *= frictionMultiplier;
        s.vy = vy * (double) 0.98F;
        s.vz *= frictionMultiplier;
    }

    private void travelInFluid(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w,
                               float strafe, float forward, float halfWidth, float height) {
        boolean falling = s.vy <= 0.0D;
        double startY = s.y;
        double gravity = effectiveGravity(s, env);
        s.lastFrictionMultiplier = 0.8F;

        if (s.inWater) {
            float slowdown = in.sprint ? 0.9F : 0.8F;
            float speed = 0.02F;
            float efficiency = (float) env.waterMovementEfficiency();
            if (!s.onGround) {
                efficiency *= 0.5F;
            }
            if (efficiency > 0.0F) {
                slowdown += (0.54600006F - slowdown) * efficiency;
                speed += (env.speed(in.sprint) - speed) * efficiency;
            }
            if (env.dolphinsGrace()) {
                slowdown = 0.96F;
            }
            s.lastFrictionMultiplier = slowdown;
            moveRelative(s, in, speed, strafe, forward);
            move(s, in, env, w, s.vx, s.vy, s.vz, halfWidth, height);
            if (s.horizontalCollision && isClimbable(s, w)) {
                s.vy = 0.2D;
            }
            s.vx *= slowdown;
            s.vy *= (double) 0.8F;
            s.vz *= slowdown;
            fluidFallingAdjust(s, in, gravity, falling);
        } else {
            moveRelative(s, in, 0.02F, strafe, forward);
            move(s, in, env, w, s.vx, s.vy, s.vz, halfWidth, height);
            if (s.lavaHeight <= jumpThreshold(env, in)) {
                s.vx *= 0.5D;
                s.vy *= (double) 0.8F;
                s.vz *= 0.5D;
                fluidFallingAdjust(s, in, gravity, falling);
            } else {
                s.vx *= 0.5D;
                s.vy *= 0.5D;
                s.vz *= 0.5D;
            }
            if (gravity != 0.0D) {
                s.vy += -gravity / 4.0D;
            }
        }

        // Climbing out onto a ledge.
        if (s.horizontalCollision && isFree(w, s, halfWidth, height, s.vx, s.vy + (double) 0.6F - s.y + startY, s.vz)) {
            s.vy = (double) 0.3F;
        }
    }

    private static void fluidFallingAdjust(PlayerState s, MovementInput in, double gravity, boolean falling) {
        if (gravity != 0.0D && !in.sprint) {
            if (falling && Math.abs(s.vy - 0.005D) >= 0.003D && Math.abs(s.vy - gravity / 16.0D) < 0.003D) {
                s.vy = -0.003D;
            } else {
                s.vy = s.vy - gravity / 16.0D;
            }
        }
    }

    private void travelGliding(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w,
                               float halfWidth, float height) {
        double[] look = look(in);
        float pitchRadians = in.pitch * MathHelper.DEG_TO_RAD;
        double lookHorizontal = Math.sqrt(look[0] * look[0] + look[2] * look[2]);
        double speed = Math.sqrt(s.vx * s.vx + s.vz * s.vz);
        double gravity = effectiveGravity(s, env);
        double cos = Math.cos(pitchRadians);
        double lift = cos * cos;

        s.vy += gravity * (-1.0D + lift * 0.75D);
        if (s.vy < 0.0D && lookHorizontal > 0.0D) {
            double d = s.vy * -0.1D * lift;
            s.vx += look[0] * d / lookHorizontal;
            s.vy += d;
            s.vz += look[2] * d / lookHorizontal;
        }
        if (pitchRadians < 0.0F && lookHorizontal > 0.0D) {
            double d = speed * (double) (-MathHelper.sin(trig(in), pitchRadians)) * 0.04D;
            s.vx += -look[0] * d / lookHorizontal;
            s.vy += d * 3.2D;
            s.vz += -look[2] * d / lookHorizontal;
        }
        if (lookHorizontal > 0.0D) {
            s.vx += (look[0] / lookHorizontal * speed - s.vx) * 0.1D;
            s.vz += (look[2] / lookHorizontal * speed - s.vz) * 0.1D;
        }
        s.vx *= (double) 0.99F;
        s.vy *= (double) 0.98F;
        s.vz *= (double) 0.99F;
        s.lastFrictionMultiplier = 0.99F;
        move(s, in, env, w, s.vx, s.vy, s.vz, halfWidth, height);
    }

    private static double effectiveGravity(PlayerState s, PhysicsEnvironment env) {
        return s.vy <= 0.0D && env.slowFalling() ? Math.min(env.gravity(), 0.01D) : env.gravity();
    }

    private static boolean trig(MovementInput in) {
        return (in.model & MovementInput.Model.TRIG_DOUBLE) != 0;
    }

    /** Entity.getLookAngle (calculateViewVector) with the client's sine table. */
    private static double[] look(MovementInput in) {
        boolean trig = trig(in);
        float pitch = in.pitch * MathHelper.DEG_TO_RAD;
        float yaw = -in.yaw * MathHelper.DEG_TO_RAD;
        float cosYaw = MathHelper.cos(trig, yaw);
        float sinYaw = MathHelper.sin(trig, yaw);
        float cosPitch = MathHelper.cos(trig, pitch);
        float sinPitch = MathHelper.sin(trig, pitch);
        return new double[] {(double) (sinYaw * cosPitch), (double) (-sinPitch), (double) (cosYaw * cosPitch)};
    }

    private static double lookY(MovementInput in) {
        return (double) (-MathHelper.sin(trig(in), in.pitch * MathHelper.DEG_TO_RAD));
    }

    private void moveRelative(PlayerState s, MovementInput in, float speed, float strafe, float forward) {
        double ix = strafe;
        double iz = forward;
        double lengthSq = ix * ix + iz * iz;
        if (lengthSq < 1.0E-7D) {
            return;
        }
        if (lengthSq > 1.0D) {
            double length = Math.sqrt(lengthSq);
            ix /= length;
            iz /= length;
        }
        ix *= speed;
        iz *= speed;
        float radians = in.yaw * MathHelper.DEG_TO_RAD;
        float sin = MathHelper.sin(trig(in), radians);
        float cos = MathHelper.cos(trig(in), radians);
        s.vx += ix * (double) cos - iz * (double) sin;
        s.vz += iz * (double) cos + ix * (double) sin;
    }

    private void handleOnClimbable(PlayerState s, MovementInput in, Region w) {
        if (!isClimbable(s, w)) {
            return;
        }
        s.fallDistance = 0.0D;
        s.vx = clamp(s.vx, -0.15F, 0.15F);
        s.vz = clamp(s.vz, -0.15F, 0.15F);
        s.vy = Math.max(s.vy, -0.15F);
        boolean inScaffolding = w.kindAt(MathHelper.floor(s.x), MathHelper.floor(s.y), MathHelper.floor(s.z)).special()
            == BlockKind.Special.SCAFFOLDING;
        if (s.vy < 0.0D && !inScaffolding && in.shift) {
            s.vy = 0.0D;
        }
    }

    private static boolean isClimbable(PlayerState s, Region w) {
        return w.isClimbable(MathHelper.floor(s.x), MathHelper.floor(s.y), MathHelper.floor(s.z));
    }

    private void jumpFromGround(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w) {
        float power = jumpPower(s, env, w);
        if (power <= 1.0E-5F) {
            return;
        }
        s.vy = (in.model & MovementInput.Model.LEGACY_JUMP) != 0 ? power : Math.max(power, s.vy);
        if (in.sprint) {
            float radians = in.yaw * MathHelper.DEG_TO_RAD;
            s.vx += (double) (-MathHelper.sin(trig(in), radians)) * 0.2D;
            s.vz += (double) MathHelper.cos(trig(in), radians) * 0.2D;
        }
    }

    private float jumpPower(PlayerState s, PhysicsEnvironment env, Region w) {
        float feet = w.kindAt(MathHelper.floor(s.x), MathHelper.floor(s.y), MathHelper.floor(s.z)).jumpFactor();
        onPos(s, 0.500001F, w);
        float below = w.kindAt(px, py, pz).jumpFactor();
        float factor = (double) feet == 1.0D ? below : feet;
        float boost = env.jumpBoost() >= 0 ? 0.1F * ((float) env.jumpBoost() + 1.0F) : 0.0F;
        return (float) env.jumpStrength() * 1.0F * factor + boost;
    }

    // ---------------------------------------------------------------- fluids (Entity.updateFluidHeightAndDoFluidPushing)

    private void updateFluids(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w, float halfWidth, float height) {
        boolean pushed = !in.flying;
        scanFluid(s, w, BlockKind.Fluid.WATER, 0.014D, pushed, halfWidth, height);
        s.inWater = fluidTouched;
        s.waterHeight = fluidHeight;
        if (s.inWater) {
            s.fallDistance = 0.0D;
        }
        scanFluid(s, w, BlockKind.Fluid.LAVA, env.ultraWarm() ? 0.007D : 0.0023333333333333335D, pushed, halfWidth, height);
        s.lavaHeight = fluidHeight;
        s.inLava = fluidHeight > 0.0D;
    }

    private void scanFluid(PlayerState s, Region w, BlockKind.Fluid type, double scale, boolean pushed,
                           float halfWidth, float height) {
        double minX = s.x - halfWidth + 0.001D;
        double minY = s.y + 0.001D;
        double minZ = s.z - halfWidth + 0.001D;
        double maxX = s.x + halfWidth - 0.001D;
        double maxY = s.y + height - 0.001D;
        double maxZ = s.z + halfWidth - 0.001D;
        int x0 = MathHelper.floor(minX);
        int x1 = (int) Math.ceil(maxX);
        int y0 = MathHelper.floor(minY);
        int y1 = (int) Math.ceil(maxY);
        int z0 = MathHelper.floor(minZ);
        int z1 = (int) Math.ceil(maxZ);

        double depth = 0.0D;
        boolean touched = false;
        double fx = 0.0D;
        double fy = 0.0D;
        double fz = 0.0D;
        int count = 0;
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    BlockKind kind = w.kindAt(x, y, z);
                    if (kind.fluid() != type) {
                        continue;
                    }
                    double top = y + fluidHeightAt(w, kind, x, y, z);
                    if (top >= minY) {
                        touched = true;
                        depth = Math.max(top - minY, depth);
                        if (pushed) {
                            double[] flow = flow(w, kind, x, y, z);
                            if (depth < 0.4D) {
                                flow[0] *= depth;
                                flow[1] *= depth;
                                flow[2] *= depth;
                            }
                            fx += flow[0];
                            fy += flow[1];
                            fz += flow[2];
                            count++;
                        }
                    }
                }
            }
        }
        double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (length > 0.0D) {
            if (count > 0) {
                fx /= count;
                fy /= count;
                fz /= count;
            }
            fx *= scale;
            fy *= scale;
            fz *= scale;
            double pushLength = Math.sqrt(fx * fx + fy * fy + fz * fz);
            if (Math.abs(s.vx) < 0.003D && Math.abs(s.vz) < 0.003D && pushLength < 0.0045000000000000005D) {
                double n = pushLength < 1.0E-5D ? 0.0D : 0.0045000000000000005D / pushLength;
                fx *= n;
                fy *= n;
                fz *= n;
            }
            s.vx += fx;
            s.vy += fy;
            s.vz += fz;
        }
        fluidHeight = depth;
        fluidTouched = touched;
    }

    /** FluidState.getHeight: a full block when the same fluid is above. */
    private static float fluidHeightAt(Region w, BlockKind kind, int x, int y, int z) {
        return w.kindAt(x, y + 1, z).fluid() == kind.fluid() ? 1.0F : kind.ownHeight();
    }

    /** FlowingFluid.getFlow, normalized. */
    private static double[] flow(Region w, BlockKind kind, int x, int y, int z) {
        double dx = 0.0D;
        double dz = 0.0D;
        float own = kind.ownHeight();
        for (int d = 0; d < 4; d++) {
            int sx = d == 2 ? -1 : d == 3 ? 1 : 0;
            int sz = d == 0 ? -1 : d == 1 ? 1 : 0;
            BlockKind side = w.kindAt(x + sx, y, z + sz);
            if (!affectsFlow(side, kind)) {
                continue;
            }
            float sideHeight = side.ownHeight();
            float difference = 0.0F;
            if (sideHeight == 0.0F) {
                if (!side.blocksMotion()) {
                    BlockKind below = w.kindAt(x + sx, y - 1, z + sz);
                    if (affectsFlow(below, kind)) {
                        sideHeight = below.ownHeight();
                        if (sideHeight > 0.0F) {
                            difference = own - (sideHeight - 0.8888889F);
                        }
                    }
                }
            } else if (sideHeight > 0.0F) {
                difference = own - sideHeight;
            }
            if (difference != 0.0F) {
                dx += (double) ((float) sx * difference);
                dz += (double) ((float) sz * difference);
            }
        }
        double fy = 0.0D;
        if (kind.fluidFalling()) {
            for (int d = 0; d < 4; d++) {
                int sx = d == 2 ? -1 : d == 3 ? 1 : 0;
                int sz = d == 0 ? -1 : d == 1 ? 1 : 0;
                int bit = d == 0 ? BlockKind.NORTH : d == 1 ? BlockKind.SOUTH : d == 2 ? BlockKind.WEST : BlockKind.EAST;
                if (isSolidFace(w.kindAt(x + sx, y, z + sz), kind, bit) || isSolidFace(w.kindAt(x + sx, y + 1, z + sz), kind, bit)) {
                    double length = Math.sqrt(dx * dx + dz * dz);
                    if (length < 1.0E-5D) {
                        dx = 0.0D;
                        dz = 0.0D;
                    } else {
                        dx /= length;
                        dz /= length;
                    }
                    fy = -6.0D;
                    break;
                }
            }
        }
        double length = Math.sqrt(dx * dx + fy * fy + dz * dz);
        if (length < 1.0E-5D) {
            return new double[3];
        }
        return new double[] {dx / length, fy / length, dz / length};
    }

    private static boolean affectsFlow(BlockKind other, BlockKind fluid) {
        return !other.hasFluid() || other.fluid() == fluid.fluid();
    }

    private static boolean isSolidFace(BlockKind other, BlockKind fluid, int face) {
        if (other.fluid() == fluid.fluid()) {
            return false;
        }
        return (other.sturdySides() & face) != 0;
    }

    private static boolean containsAnyLiquid(Region w, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int x0 = MathHelper.floor(minX);
        int x1 = (int) Math.ceil(maxX);
        int y0 = MathHelper.floor(minY);
        int y1 = (int) Math.ceil(maxY);
        int z0 = MathHelper.floor(minZ);
        int z1 = (int) Math.ceil(maxZ);
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    if (w.kindAt(x, y, z).hasFluid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isFree(Region w, PlayerState s, float halfWidth, float height, double dx, double dy, double dz) {
        double minX = s.x - halfWidth + dx;
        double minY = s.y + dy;
        double minZ = s.z - halfWidth + dz;
        double maxX = s.x + halfWidth + dx;
        double maxY = s.y + height + dy;
        double maxZ = s.z + halfWidth + dz;
        return !w.boxes().anyIntersects(minX, minY, minZ, maxX, maxY, maxZ)
            && !containsAnyLiquid(w, minX, minY, minZ, maxX, maxY, maxZ);
    }

    // ---------------------------------------------------------------- blocks the player is inside

    /**
     * Entity.applyEffectsFromBlocks (1.21.2+): blocks the box passed through this tick slow or push the
     * player. The slowdown applies to the next move.
     */
    private void applyEffectsFromBlocks(PlayerState s, PhysicsEnvironment env, Region w, float halfWidth, float height,
                                        double startX, double startY, double startZ) {
        double minX = Math.min(startX, s.x) - halfWidth + 1.0E-5D;
        double minY = Math.min(startY, s.y) + 1.0E-5D;
        double minZ = Math.min(startZ, s.z) - halfWidth + 1.0E-5D;
        double maxX = Math.max(startX, s.x) + halfWidth - 1.0E-5D;
        double maxY = Math.max(startY, s.y) + height - 1.0E-5D;
        double maxZ = Math.max(startZ, s.z) + halfWidth - 1.0E-5D;
        int feetX = MathHelper.floor(s.x);
        int feetY = MathHelper.floor(s.y);
        int feetZ = MathHelper.floor(s.z);
        for (int x = MathHelper.floor(minX); x <= MathHelper.floor(maxX); x++) {
            for (int y = MathHelper.floor(minY); y <= MathHelper.floor(maxY); y++) {
                for (int z = MathHelper.floor(minZ); z <= MathHelper.floor(maxZ); z++) {
                    BlockKind kind = w.kindAt(x, y, z);
                    switch (kind.stuck()) {
                        case COBWEB -> stick(s, 0.25D, (double) 0.05F, 0.25D);
                        case BERRY_BUSH -> stick(s, (double) 0.8F, 0.75D, (double) 0.8F);
                        case POWDER_SNOW -> {
                            if (x == feetX && y == feetY && z == feetZ) {
                                s.inPowderSnow = true;
                                stick(s, (double) 0.9F, 1.5D, (double) 0.9F);
                            }
                        }
                        default -> {
                        }
                    }
                    if (kind.bubble() != BlockKind.Bubble.NONE) {
                        boolean down = kind.bubble() == BlockKind.Bubble.DOWN;
                        if (w.kindAt(x, y + 1, z).special() == BlockKind.Special.AIR) {
                            s.vy = down ? Math.max(-0.9D, s.vy - 0.03D) : Math.min(1.8D, s.vy + 0.1D);
                        } else {
                            s.vy = down ? Math.max(-0.3D, s.vy - 0.03D) : Math.min(0.7D, s.vy + 0.06D);
                            s.fallDistance = 0.0D;
                        }
                    }
                    if (kind.special() == BlockKind.Special.HONEY && isSlidingDownHoney(s, x, y, z, halfWidth)) {
                        if (s.vy < -0.13D) {
                            double factor = -0.05D / s.vy;
                            s.vx *= factor;
                            s.vz *= factor;
                        }
                        s.vy = -0.05D;
                        s.fallDistance = 0.0D;
                    }
                }
            }
        }
    }

    private static void stick(PlayerState s, double x, double y, double z) {
        s.fallDistance = 0.0D;
        s.stuckX = x;
        s.stuckY = y;
        s.stuckZ = z;
    }

    private static boolean isSlidingDownHoney(PlayerState s, int x, int y, int z, float halfWidth) {
        if (s.onGround || s.y > y + 0.9375D - 1.0E-7D || s.vy >= -0.08D) {
            return false;
        }
        double dx = Math.abs(x + 0.5D - s.x);
        double dz = Math.abs(z + 0.5D - s.z);
        double limit = 0.4375D + halfWidth;
        return dx + 1.0E-7D > limit || dz + 1.0E-7D > limit;
    }

    // ---------------------------------------------------------------- Entity.move

    private void move(PlayerState s, MovementInput in, PhysicsEnvironment env, Region w,
                      double mx, double my, double mz, float halfWidth, float height) {
        float step = (float) env.stepHeight();
        double minX = s.x - halfWidth;
        double minY = s.y;
        double minZ = s.z - halfWidth;
        double maxX = s.x + halfWidth;
        double maxY = s.y + height;
        double maxZ = s.z + halfWidth;
        BoxList boxes = w.boxes();
        boxes.applyContext(s.y, in.shift, env.leatherBoots(), s.fallDistance);

        // Cobwebs and the like: the move is scaled and the velocity dropped.
        if (s.stuckX * s.stuckX + s.stuckY * s.stuckY + s.stuckZ * s.stuckZ > 1.0E-7D) {
            mx *= s.stuckX;
            my *= s.stuckY;
            mz *= s.stuckZ;
            s.stuckX = 0.0D;
            s.stuckY = 0.0D;
            s.stuckZ = 0.0D;
            s.vx = 0.0D;
            s.vy = 0.0D;
            s.vz = 0.0D;
        }

        // Sneaking keeps the player from walking off an edge.
        if (!in.flying && my <= 0.0D && in.shift) {
            if ((in.model & MovementInput.Model.LEGACY_EDGE) != 0) {
                if (isAboveGroundLegacy(s, boxes, step, minX, minY, minZ, maxX, maxY, maxZ)) {
                    backOffLegacy(boxes, step, mx, mz, minX, minY, minZ, maxX, maxY, maxZ);
                    mx = rx;
                    mz = rz;
                }
            } else if (isAboveGround(s, boxes, step, minX, minY, minZ, maxX, maxZ)) {
                double dx = mx;
                double dz = mz;
                double stepX = Math.signum(dx) * 0.05D;
                double stepZ = Math.signum(dz) * 0.05D;
                while (dx != 0.0D && canFallAtLeast(boxes, minX, minY, minZ, maxX, maxZ, dx, 0.0D, step)) {
                    if (Math.abs(dx) <= 0.05D) {
                        dx = 0.0D;
                        break;
                    }
                    dx -= stepX;
                }
                while (dz != 0.0D && canFallAtLeast(boxes, minX, minY, minZ, maxX, maxZ, 0.0D, dz, step)) {
                    if (Math.abs(dz) <= 0.05D) {
                        dz = 0.0D;
                        break;
                    }
                    dz -= stepZ;
                }
                while (dx != 0.0D && dz != 0.0D && canFallAtLeast(boxes, minX, minY, minZ, maxX, maxZ, dx, dz, step)) {
                    if (Math.abs(dx) <= 0.05D) {
                        dx = 0.0D;
                    } else {
                        dx -= stepX;
                    }
                    if (Math.abs(dz) <= 0.05D) {
                        dz = 0.0D;
                    } else {
                        dz -= stepZ;
                    }
                }
                mx = dx;
                mz = dz;
            }
        }

        if ((in.model & MovementInput.Model.LEGACY_STEP) != 0) {
            collideLegacy(s, boxes, step, mx, my, mz, minX, minY, minZ, maxX, maxY, maxZ);
        } else {
            collide(s, boxes, step, mx, my, mz, minX, minY, minZ, maxX, maxY, maxZ);
        }
        double cx = rx;
        double cy = ry;
        double cz = rz;

        double collidedSq = cx * cx + cy * cy + cz * cz;
        if (collidedSq > 1.0E-7D || (mx * mx + my * my + mz * mz) - collidedSq < 1.0E-7D) {
            s.x += cx;
            s.y += cy;
            s.z += cz;
        }

        boolean xCollision = !MathHelper.equal(mx, cx);
        boolean zCollision = !MathHelper.equal(mz, cz);
        s.horizontalCollision = xCollision || zCollision;
        s.verticalCollision = my != cy;
        boolean below = s.verticalCollision && my < 0.0D;
        s.onGround = below;
        checkSupportingBlock(s, boxes, below, cx, cz, halfWidth);

        if (s.onGround) {
            if (s.fallDistance > 0.0D) {
                s.landedFallDistance = s.fallDistance;
            }
            s.fallDistance = 0.0D;
        } else if (cy < 0.0D) {
            s.fallDistance -= cy;
        }

        if (s.horizontalCollision) {
            if (xCollision) s.vx = 0.0D;
            if (zCollision) s.vz = 0.0D;
        }

        onPos(s, 0.2F, w);
        BlockKind landedOn = w.kindAt(px, py, pz);
        if (my != cy) {
            switch (landedOn.bounce()) {
                case SLIME -> {
                    if (in.shift) {
                        s.vy = 0.0D * s.vy;
                    } else if (s.vy < 0.0D) {
                        s.vy = -s.vy;
                    }
                }
                case BED -> {
                    if (in.shift) {
                        s.vy = 0.0D * s.vy;
                    } else if (s.vy < 0.0D) {
                        s.vy = -s.vy * (double) 0.66F;
                    }
                }
                default -> s.vy = 0.0D * s.vy;
            }
        }
        if (s.onGround && landedOn.bounce() == BlockKind.Bounce.SLIME) {
            double vertical = Math.abs(s.vy);
            if (vertical < 0.1D && !in.shift) {
                double factor = 0.4D + vertical * 0.2D;
                s.vx *= factor;
                s.vz *= factor;
            }
        }

        float speedFactor = blockSpeedFactor(s, w);
        float efficiency = (float) env.movementEfficiency();
        speedFactor = speedFactor + efficiency * (1.0F - speedFactor);
        s.vx *= speedFactor;
        s.vz *= speedFactor;
    }

    private float blockSpeedFactor(PlayerState s, Region w) {
        BlockKind feetKind = w.kindAt(MathHelper.floor(s.x), MathHelper.floor(s.y), MathHelper.floor(s.z));
        float feet = feetKind.speedFactor();
        if (feetKind.special() == BlockKind.Special.WATER || feetKind.bubble() != BlockKind.Bubble.NONE) {
            return feet;
        }
        if ((double) feet != 1.0D) {
            return feet;
        }
        onPos(s, 0.500001F, w);
        return w.kindAt(px, py, pz).speedFactor();
    }

    /** Entity.getOnPos: the supporting block's column, at the height below the feet. Result in px/py/pz. */
    private void onPos(PlayerState s, float offset, Region w) {
        if (s.hasSupport) {
            px = s.supportX;
            py = s.supportY;
            pz = s.supportZ;
            if (!(offset > 1.0E-5F)) {
                return;
            }
            BlockKind kind = w.kindAt(px, py, pz);
            boolean atFeetHeight = (!((double) offset <= 0.5D) || !kind.fence()) && !kind.wallOrGate();
            if (atFeetHeight) {
                py = MathHelper.floor(s.y - (double) offset);
            }
            return;
        }
        px = MathHelper.floor(s.x);
        py = MathHelper.floor(s.y - (double) offset);
        pz = MathHelper.floor(s.z);
    }

    private void checkSupportingBlock(PlayerState s, BoxList boxes, boolean onGround, double cx, double cz, float halfWidth) {
        if (!onGround) {
            s.onGroundNoBlocks = false;
            s.hasSupport = false;
            return;
        }
        double minX = s.x - halfWidth;
        double minZ = s.z - halfWidth;
        double maxX = s.x + halfWidth;
        double maxZ = s.z + halfWidth;
        double minY = s.y - 1.0E-6D;
        double maxY = s.y;

        boolean found = findSupportingBlock(s, boxes, minX, minY, minZ, maxX, maxY, maxZ);
        if (!found && !s.onGroundNoBlocks) {
            found = findSupportingBlock(s, boxes, minX - cx, minY, minZ - cz, maxX - cx, maxY, maxZ - cz);
        }
        s.hasSupport = found;
        s.onGroundNoBlocks = !found;
    }

    /** Level.findSupportingBlock: the colliding block closest to the player's position. Writes into the support fields. */
    private boolean findSupportingBlock(PlayerState s, BoxList boxes, double minX, double minY, double minZ,
                                        double maxX, double maxY, double maxZ) {
        boolean found = false;
        double best = Double.MAX_VALUE;
        int bx = 0;
        int by = 0;
        int bz = 0;
        for (int i = 0; i < boxes.size(); i++) {
            if (!boxes.intersects(i, minX, minY, minZ, maxX, maxY, maxZ)) {
                continue;
            }
            int x = boxes.blockX(i);
            int y = boxes.blockY(i);
            int z = boxes.blockZ(i);
            double dx = x + 0.5D - s.x;
            double dy = y + 0.5D - s.y;
            double dz = z + 0.5D - s.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < best || distance == best && (!found || compare(bx, by, bz, x, y, z) < 0)) {
                found = true;
                best = distance;
                bx = x;
                by = y;
                bz = z;
            }
        }
        if (found) {
            s.supportX = bx;
            s.supportY = by;
            s.supportZ = bz;
        }
        return found;
    }

    /** Vec3i.compareTo: y, then z, then x. */
    private static int compare(int ax, int ay, int az, int bx, int by, int bz) {
        if (ay != by) return Integer.compare(ay, by);
        if (az != bz) return Integer.compare(az, bz);
        return Integer.compare(ax, bx);
    }

    private boolean isAboveGround(PlayerState s, BoxList boxes, float step, double minX, double minY, double minZ,
                                  double maxX, double maxZ) {
        return s.onGround || s.fallDistance < (double) step
            && !canFallAtLeast(boxes, minX, minY, minZ, maxX, maxZ, 0.0D, 0.0D, (double) step - s.fallDistance);
    }

    private static boolean canFallAtLeast(BoxList boxes, double minX, double minY, double minZ, double maxX, double maxZ,
                                          double dx, double dz, double distance) {
        return !boxes.anyIntersects(minX + 1.0E-7D + dx, minY - distance - 1.0E-7D, minZ + 1.0E-7D + dz,
            maxX - 1.0E-7D + dx, minY, maxZ - 1.0E-7D + dz);
    }

    /** Before 1.20.5: ground below within the step height. */
    private static boolean isAboveGroundLegacy(PlayerState s, BoxList boxes, float step, double minX, double minY, double minZ,
                                               double maxX, double maxY, double maxZ) {
        double dy = s.fallDistance - step;
        return s.onGround || s.fallDistance < step
            && boxes.anyIntersects(minX, minY + dy, minZ, maxX, maxY + dy, maxZ);
    }

    /** Before 1.20.5: the whole box is moved down by the step height and pulled back 0.05 at a time. Result in rx/rz. */
    private void backOffLegacy(BoxList boxes, float step, double mx, double mz, double minX, double minY, double minZ,
                               double maxX, double maxY, double maxZ) {
        double dx = mx;
        double dz = mz;
        while (dx != 0.0D && !boxes.anyIntersects(minX + dx, minY - step, minZ, maxX + dx, maxY - step, maxZ)) {
            dx = backOff(dx);
        }
        while (dz != 0.0D && !boxes.anyIntersects(minX, minY - step, minZ + dz, maxX, maxY - step, maxZ + dz)) {
            dz = backOff(dz);
        }
        while (dx != 0.0D && dz != 0.0D && !boxes.anyIntersects(minX + dx, minY - step, minZ + dz, maxX + dx, maxY - step, maxZ + dz)) {
            dx = backOff(dx);
            dz = backOff(dz);
        }
        rx = dx;
        rz = dz;
    }

    private static double backOff(double d) {
        if (d < 0.05D && d >= -0.05D) {
            return 0.0D;
        }
        return d > 0.0D ? d - 0.05D : d + 0.05D;
    }

    // ---------------------------------------------------------------- Entity.collide

    /** Collision with step-up (1.21+ candidate heights), result in rx/ry/rz. */
    private void collide(PlayerState s, BoxList boxes, float step, double mx, double my, double mz,
                         double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (mx * mx + my * my + mz * mz == 0.0D) {
            rx = mx;
            ry = my;
            rz = mz;
        } else {
            collideWithShapes(boxes, mx, my, mz, minX, minY, minZ, maxX, maxY, maxZ);
        }
        double cx = rx;
        double cy = ry;
        double cz = rz;

        boolean xBlocked = mx != cx;
        boolean yBlocked = my != cy;
        boolean zBlocked = mz != cz;
        boolean landed = yBlocked && my < 0.0D;
        if (step > 0.0F && (landed || s.onGround) && (xBlocked || zBlocked)) {
            double minY1 = landed ? minY + cy : minY;
            double maxY1 = landed ? maxY + cy : maxY;

            // The space the step may use: the box expanded towards the move and up by the step height.
            double qMinX = mx < 0.0D ? minX + mx : minX;
            double qMaxX = mx > 0.0D ? maxX + mx : maxX;
            double qMinZ = mz < 0.0D ? minZ + mz : minZ;
            double qMaxZ = mz > 0.0D ? maxZ + mz : maxZ;
            double qMinY = minY1;
            double qMaxY = maxY1 + (double) step;
            if (!landed) {
                qMinY += (double) -1.0E-5F;
            }

            stepShapes.clear();
            int lastShape = -1;
            for (int i = 0; i < boxes.size(); i++) {
                int shape = boxes.shape(i);
                if (shape == lastShape) {
                    continue;
                }
                lastShape = shape;
                if (shapeIntersects(boxes, i, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                    for (int j = i; j < boxes.size() && boxes.shape(j) == shape; j++) {
                        if (boxes.active(j)) {
                            stepShapes.copyFrom(boxes, j);
                        }
                    }
                }
            }

            int count = collectStepHeights(minY1, step, (float) cy);
            double horizontal = cx * cx + cz * cz;
            for (int k = 0; k < count; k++) {
                collideWithShapes(stepShapes, mx, stepHeights[k], mz, minX, minY1, minZ, maxX, maxY1, maxZ);
                if (rx * rx + rz * rz > horizontal) {
                    double shift = minY - minY1;
                    ry = ry - shift;
                    return;
                }
            }
        }
        rx = cx;
        ry = cy;
        rz = cz;
    }

    /** Step-up as clients before 1.21 do it: the full step, a lift then slide, and the better of both. Result in rx/ry/rz. */
    private void collideLegacy(PlayerState s, BoxList boxes, float step, double mx, double my, double mz,
                               double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (mx * mx + my * my + mz * mz == 0.0D) {
            rx = mx;
            ry = my;
            rz = mz;
        } else {
            collideWithShapes(boxes, mx, my, mz, minX, minY, minZ, maxX, maxY, maxZ);
        }
        double cx = rx;
        double cy = ry;
        double cz = rz;
        boolean grounded = s.onGround || my != cy && my < 0.0D;
        if (step > 0.0F && grounded && (mx != cx || mz != cz)) {
            // Straight up by the step height while moving.
            collideWithShapes(boxes, mx, step, mz, minX, minY, minZ, maxX, maxY, maxZ);
            double ax = rx;
            double ay = ry;
            double az = rz;
            // Lift in place over the whole path, then slide at that height.
            collideWithShapes(boxes, 0.0D, step, 0.0D,
                mx < 0.0D ? minX + mx : minX, minY, mz < 0.0D ? minZ + mz : minZ,
                mx > 0.0D ? maxX + mx : maxX, maxY, mz > 0.0D ? maxZ + mz : maxZ);
            double lift = ry;
            if (lift < step) {
                collideWithShapes(boxes, mx, 0.0D, mz, minX, minY + lift, minZ, maxX, maxY + lift, maxZ);
                double bx = rx;
                double by = ry + lift;
                double bz = rz;
                if (bx * bx + bz * bz > ax * ax + az * az) {
                    ax = bx;
                    ay = by;
                    az = bz;
                }
            }
            if (ax * ax + az * az > cx * cx + cz * cz) {
                // Back down onto whatever is below the stepped position.
                collideWithShapes(boxes, 0.0D, -ay + my, 0.0D,
                    minX + ax, minY + ay, minZ + az, maxX + ax, maxY + ay, maxZ + az);
                rx = ax;
                ry = ay + ry;
                rz = az;
                return;
            }
        }
        rx = cx;
        ry = cy;
        rz = cz;
    }

    /** Whether any box of the shape starting at {@code first} intersects the query. */
    private static boolean shapeIntersects(BoxList boxes, int first, double minX, double minY, double minZ,
                                           double maxX, double maxY, double maxZ) {
        int shape = boxes.shape(first);
        for (int j = first; j < boxes.size() && boxes.shape(j) == shape; j++) {
            if (boxes.intersects(j, minX, minY, minZ, maxX, maxY, maxZ)) {
                return true;
            }
        }
        return false;
    }

    /** Entity.collectCandidateStepUpHeights over {@link #stepShapes}: distinct heights, ascending. */
    private int collectStepHeights(double boxMinY, float maxStep, float skip) {
        int count = 0;
        for (int i = 0; i < stepShapes.size(); i++) {
            count = addStepHeight(count, (float) (stepShapes.minY(i) - boxMinY), maxStep, skip);
            count = addStepHeight(count, (float) (stepShapes.maxY(i) - boxMinY), maxStep, skip);
        }
        java.util.Arrays.sort(stepHeights, 0, count);
        return count;
    }

    private int addStepHeight(int count, float height, float maxStep, float skip) {
        if (height < 0.0F || height == skip || height > maxStep) {
            return count;
        }
        for (int i = 0; i < count; i++) {
            if (stepHeights[i] == height) {
                return count;
            }
        }
        if (count < stepHeights.length) {
            stepHeights[count++] = height;
        }
        return count;
    }

    /** Entity.collideWithShapes: Y first, then the larger horizontal axis last. Result in rx/ry/rz. */
    private void collideWithShapes(BoxList boxes, double mx, double my, double mz,
                                   double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (boxes.size() == 0) {
            rx = mx;
            ry = my;
            rz = mz;
            return;
        }
        if (my != 0.0D) {
            my = collideY(boxes, my, minX, minY, minZ, maxX, maxY, maxZ);
            if (my != 0.0D) {
                minY += my;
                maxY += my;
            }
        }
        boolean zFirst = Math.abs(mx) < Math.abs(mz);
        if (zFirst && mz != 0.0D) {
            mz = collideZ(boxes, mz, minX, minY, minZ, maxX, maxY, maxZ);
            if (mz != 0.0D) {
                minZ += mz;
                maxZ += mz;
            }
        }
        if (mx != 0.0D) {
            mx = collideX(boxes, mx, minX, minY, minZ, maxX, maxY, maxZ);
            if (!zFirst && mx != 0.0D) {
                minX += mx;
                maxX += mx;
            }
        }
        if (!zFirst && mz != 0.0D) {
            mz = collideZ(boxes, mz, minX, minY, minZ, maxX, maxY, maxZ);
        }
        rx = mx;
        ry = my;
        rz = mz;
    }

    private static double collideX(BoxList b, double d, double minX, double minY, double minZ,
                                   double maxX, double maxY, double maxZ) {
        for (int i = 0; i < b.size(); i++) {
            if (Math.abs(d) < EPSILON) return 0.0D;
            if (b.active(i) && b.maxY(i) > minY + EPSILON && b.minY(i) <= maxY - EPSILON
                && b.maxZ(i) > minZ + EPSILON && b.minZ(i) <= maxZ - EPSILON) {
                if (d > 0.0D && b.minX(i) >= maxX - EPSILON) {
                    d = Math.min(d, b.minX(i) - maxX);
                } else if (d < 0.0D && b.maxX(i) <= minX + EPSILON) {
                    d = Math.max(d, b.maxX(i) - minX);
                }
            }
        }
        return d;
    }

    private static double collideY(BoxList b, double d, double minX, double minY, double minZ,
                                   double maxX, double maxY, double maxZ) {
        for (int i = 0; i < b.size(); i++) {
            if (Math.abs(d) < EPSILON) return 0.0D;
            if (b.active(i) && b.maxX(i) > minX + EPSILON && b.minX(i) <= maxX - EPSILON
                && b.maxZ(i) > minZ + EPSILON && b.minZ(i) <= maxZ - EPSILON) {
                if (d > 0.0D && b.minY(i) >= maxY - EPSILON) {
                    d = Math.min(d, b.minY(i) - maxY);
                } else if (d < 0.0D && b.maxY(i) <= minY + EPSILON) {
                    d = Math.max(d, b.maxY(i) - minY);
                }
            }
        }
        return d;
    }

    private static double collideZ(BoxList b, double d, double minX, double minY, double minZ,
                                   double maxX, double maxY, double maxZ) {
        for (int i = 0; i < b.size(); i++) {
            if (Math.abs(d) < EPSILON) return 0.0D;
            if (b.active(i) && b.maxX(i) > minX + EPSILON && b.minX(i) <= maxX - EPSILON
                && b.maxY(i) > minY + EPSILON && b.minY(i) <= maxY - EPSILON) {
                if (d > 0.0D && b.minZ(i) >= maxZ - EPSILON) {
                    d = Math.min(d, b.minZ(i) - maxZ);
                } else if (d < 0.0D && b.maxZ(i) <= minZ + EPSILON) {
                    d = Math.max(d, b.maxZ(i) - minZ);
                }
            }
        }
        return d;
    }

    private static double clamp(double value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }
}
