package dev.vectorguard.movement.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fluids, flight, elytra and blocks that act on the player from inside. */
class EnvironmentPhysicsTest {
    private final PlayerPhysics physics = new PlayerPhysics();
    private final Region region = new Region();

    private void tick(PlayerState s, MovementInput in, PhysicsEnvironment env, PhysicsWorld world) {
        region.load(world, s.x - 3, s.y - 3, s.z - 3, s.x + 3, s.y + 4, s.z + 3);
        physics.tick(s, in, env, region);
    }

    private static PlayerState at(double x, double y, double z, boolean onGround) {
        PlayerState s = new PlayerState();
        s.x = x;
        s.y = y;
        s.z = z;
        s.onGround = onGround;
        return s;
    }

    /** A floor at y=63 and a pool of still water of the given depth above it. */
    private static TestWorld pool(BlockKind.Fluid fluid, int depth) {
        TestWorld world = new TestWorld().floor(63, -6, 6, BlockKind.DEFAULT);
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                for (int y = 64; y < 64 + depth; y++) {
                    world.set(x, y, z, BlockKind.fluid(fluid, 8, false), TestWorld.NONE);
                }
            }
        }
        return world;
    }

    /** Horizontal distance per tick after walking forward long enough, re-centred so the world never runs out. */
    private double terminal(TestWorld world, PlayerState s, MovementInput in, PhysicsEnvironment env) {
        double moved = 0;
        for (int i = 0; i < 200; i++) {
            double before = s.z;
            tick(s, in, env, world);
            moved = s.z - before;
            s.z = 0.5;
        }
        return moved;
    }

    @Test
    void walkingThroughWaterMatchesVanilla() {
        MovementInput in = new MovementInput();
        in.forward = 1;
        // 0.02 * 0.98 / (1 - 0.8): 1.96 m/s
        double speed = terminal(pool(BlockKind.Fluid.WATER, 3), at(0.5, 64, 0.5, true), in, PhysicsEnvironment.VANILLA);
        assertEquals(0.02 * 0.98 / 0.2, speed, 1.0E-4);
    }

    @Test
    void walkingThroughLavaMatchesVanilla() {
        MovementInput in = new MovementInput();
        in.forward = 1;
        // 0.02 * 0.98 / (1 - 0.5): 0.78 m/s
        double speed = terminal(pool(BlockKind.Fluid.LAVA, 3), at(0.5, 64, 0.5, true), in, PhysicsEnvironment.VANILLA);
        assertEquals(0.02 * 0.98 / 0.5, speed, 1.0E-4);
    }

    @Test
    void depthStriderSpeedsUpWaterWalking() {
        MovementInput in = new MovementInput();
        in.forward = 1;
        PhysicsEnvironment strider = new PhysicsEnvironment(0.1F, 0.42F, 0.08, 0.6, 0.3, 0, 1, -1, -1, false, null,
            1.0D, false, false, 0.05F, false, false, false);
        double speed = terminal(pool(BlockKind.Fluid.WATER, 3), at(0.5, 64, 0.5, true), in, strider);
        // Full depth strider on the ground moves like walking on land.
        assertEquals(0.21585, speed, 2.0E-3);
    }

    @Test
    void sinksSlowlyInStillWater() {
        TestWorld world = pool(BlockKind.Fluid.WATER, 30);
        PlayerState s = at(0.5, 85, 0.5, false);
        MovementInput in = new MovementInput();
        double drop = 0;
        for (int i = 0; i < 60; i++) {
            double before = s.y;
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            drop = before - s.y;
        }
        // Terminal sinking speed 0.025 blocks per tick (0.5 m/s)
        assertEquals(0.025, drop, 1.0E-3);
        assertTrue(s.inWater);
    }

    @Test
    void holdingJumpSwimsUp() {
        TestWorld world = pool(BlockKind.Fluid.WATER, 30);
        PlayerState s = at(0.5, 70, 0.5, false);
        MovementInput in = new MovementInput();
        in.jump = true;
        double start = s.y;
        for (int i = 0; i < 20; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertTrue(s.y > start + 1.0, "y=" + s.y);
    }

    @Test
    void sprintSwimmingFollowsTheLook() {
        TestWorld world = pool(BlockKind.Fluid.WATER, 30);
        PlayerState s = at(0.5, 80, 0.5, false);
        MovementInput in = new MovementInput();
        in.forward = 1;
        in.sprint = true;
        in.swimming = true;
        in.lyingPose = true;
        in.pitch = 45;
        double start = s.y;
        for (int i = 0; i < 20; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            s.z = 0.5;
        }
        assertTrue(s.y < start - 1.0, "dove to " + s.y);
    }

    @Test
    void waterCurrentPushes() {
        TestWorld world = new TestWorld().floor(63, -6, 6, BlockKind.DEFAULT);
        // A stream flowing towards +x: levels fall off along x.
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                int amount = Math.max(1, 7 - (x + 6) / 2);
                world.set(x, 64, z, BlockKind.fluid(BlockKind.Fluid.WATER, amount, false), TestWorld.NONE);
            }
        }
        PlayerState s = at(0.5, 64, 0.5, true);
        MovementInput in = new MovementInput();
        for (int i = 0; i < 10; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertTrue(s.x > 0.55, "pushed to x=" + s.x);
    }

    @Test
    void creativeFlightMatchesVanilla() {
        TestWorld world = new TestWorld();
        PlayerState s = at(0.5, 100, 0.5, false);
        MovementInput in = new MovementInput();
        in.forward = 1;
        in.flying = true;
        PhysicsEnvironment env = PhysicsEnvironment.VANILLA.withFlight(true, 0.05F);
        // 0.05 * 0.98 / (1 - 0.91): 10.89 m/s; sprinting doubles it
        assertEquals(0.05 * 0.98 / 0.09, terminal(world, s, in, env), 1.0E-3);
        in.sprint = true;
        assertEquals(0.1 * 0.98 / 0.09, terminal(world, at(0.5, 100, 0.5, false), in, env), 1.0E-3);
        assertEquals(100.0, s.y, 1.0E-9);
    }

    @Test
    void creativeFlightRisesWithJump() {
        PlayerState s = at(0.5, 100, 0.5, false);
        MovementInput in = new MovementInput();
        in.flying = true;
        in.jump = true;
        PhysicsEnvironment env = PhysicsEnvironment.VANILLA.withFlight(true, 0.05F);
        double rise = 0;
        for (int i = 0; i < 40; i++) {
            double before = s.y;
            tick(s, in, env, new TestWorld());
            rise = s.y - before;
        }
        // 0.15 added per tick, 0.6 kept: 0.15 * 0.6 / 0.4 + 0.15 = 0.375
        assertEquals(0.375, rise, 1.0E-3);
    }

    @Test
    void cobwebSlowsAFall() {
        TestWorld world = new TestWorld().floor(50, -3, 3, BlockKind.DEFAULT);
        for (int y = 60; y < 70; y++) {
            world.set(0, y, 0, BlockKind.AIR.withStuck(BlockKind.Stuck.COBWEB), TestWorld.NONE);
        }
        PlayerState s = at(0.5, 72, 0.5, false);
        MovementInput in = new MovementInput();
        double maxDrop = 0;
        int ticksInWeb = 0;
        for (int i = 0; i < 80; i++) {
            double before = s.y;
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            if (before < 70 && s.y > 61) {
                ticksInWeb++;
                maxDrop = Math.max(maxDrop, before - s.y);
            }
        }
        assertTrue(maxDrop < 0.05, "fell " + maxDrop + " per tick in the web");
        assertTrue(ticksInWeb > 40);
    }

    @Test
    void bubbleColumnLiftsAndDragDownPulls() {
        TestWorld up = new TestWorld().floor(63, -3, 3, BlockKind.DEFAULT);
        TestWorld down = new TestWorld().floor(63, -3, 3, BlockKind.DEFAULT);
        for (int y = 64; y < 80; y++) {
            up.set(0, y, 0, BlockKind.fluid(BlockKind.Fluid.WATER, 8, false).withBubble(BlockKind.Bubble.UP), TestWorld.NONE);
            down.set(0, y, 0, BlockKind.fluid(BlockKind.Fluid.WATER, 8, false).withBubble(BlockKind.Bubble.DOWN), TestWorld.NONE);
        }
        PlayerState rising = at(0.5, 66, 0.5, false);
        PlayerState sinking = at(0.5, 76, 0.5, false);
        MovementInput in = new MovementInput();
        for (int i = 0; i < 20; i++) {
            tick(rising, in, PhysicsEnvironment.VANILLA, up);
            tick(sinking, in, PhysicsEnvironment.VANILLA, down);
        }
        assertTrue(rising.y > 70, "rose to " + rising.y);
        assertTrue(sinking.y < 72, "sank to " + sinking.y);
    }

    @Test
    void honeyWallSlowsTheSlide() {
        TestWorld world = new TestWorld().floor(40, -3, 3, BlockKind.DEFAULT);
        double[][] honey = {{1 / 16.0, 0, 1 / 16.0, 15 / 16.0, 15 / 16.0, 15 / 16.0}};
        for (int y = 41; y < 70; y++) {
            world.set(0, y, 1, BlockKind.AIR.withSpecial(BlockKind.Special.HONEY), honey);
        }
        // Pressed against the honey (its side is at z = 1 + 1/16)
        PlayerState s = at(0.5, 65, 0.7625, false);
        s.vy = -0.3;
        MovementInput in = new MovementInput();
        for (int i = 0; i < 5; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        double before = s.y;
        tick(s, in, PhysicsEnvironment.VANILLA, world);
        assertTrue(before - s.y < 0.1, "slid " + (before - s.y));
    }

    @Test
    void scaffoldingHoldsUntilSneaking() {
        BlockKind scaffold = new BlockKind(0.6F, 1.0F, 1.0F, BlockKind.Bounce.NONE, true, false, false, false)
            .withSpecial(BlockKind.Special.SCAFFOLDING);
        TestWorld world = new TestWorld() {
            @Override
            public void addCollisionBoxes(int x, int y, int z, BoxList out) {
                if (x == 0 && z == 0 && y >= 61 && y <= 63) {
                    out.add(x, y, z, x, y + 14 / 16.0, z, x + 1, y + 1, z + 1, BoxList.SCAFFOLD_TOP);
                    return;
                }
                super.addCollisionBoxes(x, y, z, out);
            }
        };
        world.floor(60, -3, 3, BlockKind.DEFAULT);
        for (int y = 61; y <= 63; y++) {
            world.set(0, y, 0, scaffold, TestWorld.NONE);
        }
        PlayerState s = at(0.5, 64, 0.5, true);
        s.vy = -0.0784;
        MovementInput in = new MovementInput();
        for (int i = 0; i < 10; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertEquals(64.0, s.y, 1.0E-9);
        in.shift = true;
        in.crouchPose = true;
        for (int i = 0; i < 40; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
        }
        assertTrue(s.y < 63, "climbed down to " + s.y);
    }

    @Test
    void powderSnowSwallowsPlayersWithoutLeatherBoots() {
        TestWorld world = new TestWorld() {
            @Override
            public void addCollisionBoxes(int x, int y, int z, BoxList out) {
                if (y == 61 || y == 62) {
                    out.add(x, y, z, x, y, z, x + 1, y + 1, z + 1, BoxList.POWDER_WALKABLE);
                    return;
                }
                super.addCollisionBoxes(x, y, z, out);
            }
        };
        world.floor(60, -3, 3, BlockKind.DEFAULT);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                world.set(x, 61, z, BlockKind.AIR.withStuck(BlockKind.Stuck.POWDER_SNOW), TestWorld.NONE);
                world.set(x, 62, z, BlockKind.AIR.withStuck(BlockKind.Stuck.POWDER_SNOW), TestWorld.NONE);
            }
        }
        MovementInput in = new MovementInput();
        PlayerState barefoot = at(0.5, 63, 0.5, true);
        PlayerState booted = at(0.5, 63, 0.5, true);
        PhysicsEnvironment boots = new PhysicsEnvironment(0.1F, 0.42F, 0.08, 0.6, 0.3, 0, 1, -1, -1, false, null,
            0, false, false, 0.05F, false, true, false);
        for (int i = 0; i < 60; i++) {
            tick(barefoot, in, PhysicsEnvironment.VANILLA, world);
            tick(booted, in, boots, world);
        }
        assertTrue(barefoot.y < 62, "sank to " + barefoot.y);
        assertEquals(63.0, booted.y, 1.0E-9);
    }

    @Test
    void elytraGlidesForwardAndDown() {
        PlayerState s = at(0.5, 200, 0.5, false);
        s.vz = 0.5;
        MovementInput in = new MovementInput();
        in.gliding = true;
        in.lyingPose = true;
        in.pitch = 10;
        PhysicsEnvironment env = PhysicsEnvironment.VANILLA.withGlide(true);
        for (int i = 0; i < 100; i++) {
            tick(s, in, env, new TestWorld());
        }
        assertTrue(s.z > 30, "glided to z=" + s.z);
        assertTrue(s.y < 200 && s.y > 150, "y=" + s.y);
    }

    @Test
    void fireworkRocketsAccelerateTheGlide() {
        MovementInput in = new MovementInput();
        in.gliding = true;
        in.lyingPose = true;
        in.pitch = -20;
        PhysicsEnvironment env = PhysicsEnvironment.VANILLA.withGlide(true);
        PlayerState plain = at(0.5, 200, 0.5, false);
        PlayerState boosted = at(0.5, 200, 0.5, false);
        for (int i = 0; i < 20; i++) {
            in.rockets = 0;
            tick(plain, in, env, new TestWorld());
            in.rockets = 1;
            tick(boosted, in, env, new TestWorld());
        }
        assertTrue(boosted.z > plain.z + 10, "boosted " + boosted.z + " vs " + plain.z);
        assertTrue(Math.hypot(boosted.vx, boosted.vz) > 1.0);
    }

    @Test
    void landingReportsTheFallDistance() {
        TestWorld world = new TestWorld().floor(63, -3, 3, BlockKind.DEFAULT);
        PlayerState s = at(0.5, 74, 0.5, false);
        MovementInput in = new MovementInput();
        double landed = 0;
        for (int i = 0; i < 60 && landed == 0; i++) {
            tick(s, in, PhysicsEnvironment.VANILLA, world);
            landed = s.landedFallDistance;
        }
        assertEquals(10.0, landed, 0.5);
        assertFalse(s.landedFallDistance < 9);
    }
}
