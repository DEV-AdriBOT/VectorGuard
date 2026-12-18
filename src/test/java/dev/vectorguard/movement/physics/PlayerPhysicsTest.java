package dev.vectorguard.movement.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the engine against well-known vanilla movement numbers. */
class PlayerPhysicsTest {
    private final PlayerPhysics physics = new PlayerPhysics();
    private final Region region = new Region();

    private static PlayerState standingAt(double x, double y, double z) {
        PlayerState s = new PlayerState();
        s.x = x;
        s.y = y;
        s.z = z;
        s.onGround = true;
        s.vy = -0.0784000015258789D;
        return s;
    }

    private void tick(PlayerState s, MovementInput in, PhysicsEnvironment env, PhysicsWorld world) {
        region.load(world, s.x - 3, s.y - 3, s.z - 3, s.x + 3, s.y + 4, s.z + 3);
        physics.tick(s, in, env, region);
    }

    private static MovementInput forward(boolean sprint) {
        MovementInput in = new MovementInput();
        in.forward = 1;
        in.sprint = sprint;
        return in;
    }

    /** Horizontal speed after walking long enough to reach terminal velocity. */
    private double terminalSpeed(MovementInput in, BlockKind floor) {
        TestWorld world = new TestWorld().floor(63, -2, 2, floor);
        // Walk along +z with yaw 0; keep re-centering x/z so the floor never runs out.
        PlayerState s = standingAt(0.5, 64, 0.5);
        double moved = 0;
        for (int i = 0; i < 200; i++) {
            double before = s.z;
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            moved = s.z - before;
            s.z = 0.5;
        }
        return moved;
    }

    @Test
    void walkingReachesVanillaSpeed() {
        // 4.317 m/s
        assertEquals(0.21585, terminalSpeed(forward(false), BlockKind.DEFAULT), 1.0E-4);
    }

    @Test
    void sprintingReachesVanillaSpeed() {
        // 5.612 m/s
        assertEquals(0.28061, terminalSpeed(forward(true), BlockKind.DEFAULT), 1.0E-4);
    }

    @Test
    void sneakingIsSlower() {
        MovementInput in = forward(false);
        in.shift = true;
        in.crouchPose = true;
        assertEquals(0.21585 * 0.3, terminalSpeed(in, BlockKind.DEFAULT), 2.0E-4);
    }

    @Test
    void soulSandSlowsAndIceSpeedsUp() {
        BlockKind soulSand = new BlockKind(0.6F, 0.4F, 1.0F, BlockKind.Bounce.NONE, false, false, false, false);
        // The 0.4 multiplies velocity after each move: 0.098 / (1 - 0.546 * 0.4) per tick
        assertEquals(0.098 / (1 - 0.546 * 0.4), terminalSpeed(forward(false), soulSand), 1.0E-4);

        // Less acceleration but far less drag: 0.13 * 0.216 / 0.98^3 * 0.98 / (1 - 0.98 * 0.91)
        double accel = 0.13 * 0.216 / Math.pow(0.98, 3) * 0.98;
        assertEquals(accel / (1 - 0.98 * 0.91), terminalSpeed(forward(true), BlockKind.friction(0.98F)), 1.0E-4);
    }

    @Test
    void jumpReachesVanillaApexAndLandsAfterTwelveTicks() {
        TestWorld world = new TestWorld().floor(63, -2, 2, BlockKind.DEFAULT);
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = new MovementInput();
        in.jump = true;

        double apex = 0;
        int landedAt = -1;
        for (int t = 1; t <= 20 && landedAt < 0; t++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            in.jump = false;
            apex = Math.max(apex, s.y - 64);
            if (s.onGround) {
                landedAt = t;
            }
        }
        assertEquals(1.2522, apex, 1.0E-4);
        assertEquals(12, landedAt);
        assertEquals(64.0, s.y, 1.0E-9);
    }

    @Test
    void firstJumpTickMatchesVanilla() {
        TestWorld world = new TestWorld().floor(63, -2, 2, BlockKind.DEFAULT);
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = new MovementInput();
        in.jump = true;
        tick(s, in, PhysicsEnvironment.VANILLA, world);
        assertEquals(64.41999998688698, s.y, 1.0E-12);
    }

    @Test
    void fallingApproachesTerminalVelocity() {
        TestWorld world = new TestWorld();
        PlayerState s = standingAt(0.5, 1000, 0.5);
        s.onGround = false;
        s.vy = 0;
        MovementInput in = new MovementInput();
        double last = 0;
        for (int i = 0; i < 400; i++) {
            double before = s.y;
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            last = before - s.y;
        }
        assertEquals(3.92 * (1 - Math.pow(0.98, 400)), last, 1.0E-4);
    }

    @Test
    void stepsUpHalfSlabWithoutJumping() {
        TestWorld world = new TestWorld().floor(63, -2, 4, BlockKind.DEFAULT);
        for (int x = -2; x <= 4; x++) {
            for (int z = 2; z <= 4; z++) {
                world.set(x, 64, z, BlockKind.DEFAULT, TestWorld.BOTTOM_SLAB);
            }
        }
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(false);
        for (int i = 0; i < 12; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertEquals(64.5, s.y, 1.0E-9);
        assertTrue(s.z > 2.3, "z=" + s.z);
    }

    @Test
    void legacyStepAlsoClimbsHalfSlab() {
        TestWorld world = new TestWorld().floor(63, -2, 4, BlockKind.DEFAULT);
        for (int x = -2; x <= 4; x++) {
            for (int z = 2; z <= 4; z++) {
                world.set(x, 64, z, BlockKind.DEFAULT, TestWorld.BOTTOM_SLAB);
            }
        }
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(false);
        in.model = MovementInput.Model.LEGACY_STEP;
        for (int i = 0; i < 12; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertEquals(64.5, s.y, 1.0E-9);
        assertTrue(s.z > 2.3, "z=" + s.z);
    }

    @Test
    void fullBlockStopsWalking() {
        TestWorld world = new TestWorld().floor(63, -2, 4, BlockKind.DEFAULT);
        for (int x = -2; x <= 4; x++) {
            world.solid(x, 64, 2);
            world.solid(x, 65, 2);
        }
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(true);
        for (int i = 0; i < 20; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertEquals(64.0, s.y, 1.0E-9);
        assertEquals(1.7, s.z, 1.0E-6);
        assertTrue(s.horizontalCollision);
    }

    @Test
    void sneakingHoldsTheEdge() {
        TestWorld world = new TestWorld();
        world.solid(0, 63, 0);
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(false);
        in.shift = true;
        in.crouchPose = true;
        for (int i = 0; i < 40; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertEquals(64.0, s.y, 1.0E-9);
        assertTrue(s.onGround);
        // The box (half width 0.3) may hang over the edge but not leave the block.
        assertTrue(s.z < 1.3 && s.z > 1.0, "z=" + s.z);
    }

    @Test
    void walkingOffAnEdgeFalls() {
        TestWorld world = new TestWorld();
        world.solid(0, 63, 0);
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(false);
        for (int i = 0; i < 40; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertTrue(s.y < 63, "y=" + s.y);
        assertFalse(s.onGround);
    }

    @Test
    void ladderClimbsAtVanillaSpeed() {
        BlockKind ladder = new BlockKind(0.6F, 1.0F, 1.0F, BlockKind.Bounce.NONE, true, false, false, false);
        TestWorld world = new TestWorld().floor(63, -2, 2, BlockKind.DEFAULT);
        for (int y = 64; y < 80; y++) {
            world.set(0, y, 0, ladder, TestWorld.NONE);
            world.solid(0, y, 1);
        }
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = forward(false);
        double rise = 0;
        for (int i = 0; i < 30; i++) {
            double before = s.y;
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            rise = s.y - before;
        }
        // 2.35 m/s
        assertEquals(0.1176, rise, 1.0E-4);
    }

    @Test
    void slimeBouncesBack() {
        BlockKind slime = new BlockKind(0.8F, 1.0F, 1.0F, BlockKind.Bounce.SLIME, false, false, false, false);
        TestWorld world = new TestWorld().floor(63, -2, 2, slime);
        PlayerState s = standingAt(0.5, 70, 0.5);
        s.onGround = false;
        s.vy = 0;
        MovementInput in = new MovementInput();
        boolean bounced = false;
        for (int i = 0; i < 40 && !bounced; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            bounced = s.vy > 0.3;
        }
        assertTrue(bounced);
    }

    @Test
    void jumpBoostRaisesTheJump() {
        TestWorld world = new TestWorld().floor(63, -2, 2, BlockKind.DEFAULT);
        PhysicsEnvironment boost = PhysicsEnvironment.VANILLA.withJumpBoost(1);
        PlayerState s = standingAt(0.5, 64, 0.5);
        MovementInput in = new MovementInput();
        in.jump = true;
        tick(s, in, boost, world);
        // 0.42 + 0.2 for jump boost II
        assertEquals(64.0 + (0.42F + 0.2F), s.y, 1.0E-6);
    }
}
