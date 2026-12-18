package dev.vectorguard.movement;

import dev.vectorguard.movement.physics.BlockKind;
import dev.vectorguard.movement.physics.MovementInput;
import dev.vectorguard.movement.physics.PhysicsEnvironment;
import dev.vectorguard.movement.physics.PlayerPhysics;
import dev.vectorguard.movement.physics.PlayerState;
import dev.vectorguard.movement.physics.Region;
import dev.vectorguard.movement.physics.TestWorld;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the tracker with a scripted client that runs the same physics, the way a vanilla client
 * would, then lets the client cheat in specific ways.
 */
class MovementTrackerTest {
    private static final MovementTracker.Probe NO_ENTITIES = (x, y, z) -> false;

    /** A client: its own state, physics and the packets it sends. */
    private static final class Client {
        final PlayerState s = new PlayerState();
        final PlayerPhysics physics = new PlayerPhysics();
        final Region region = new Region();
        final TestWorld world;
        final MovementInput in = new MovementInput();
        PhysicsEnvironment env = PhysicsEnvironment.VANILLA;
        double lastSentX;
        double lastSentY;
        double lastSentZ;
        long millis;
        Consumer<PlayerState> cheat = s -> { };
        Boolean spoofGround;
        /** Minimum move before a position is sent: 2.0E-4 on modern clients, 0.03 before 1.18.2. */
        double idleThreshold = 2.0E-4;

        Client(TestWorld world, double x, double y, double z) {
            this.world = world;
            s.x = x;
            s.y = y;
            s.z = z;
            s.onGround = true;
            s.vy = -0.0784000015258789D;
            lastSentX = x;
            lastSentY = y;
            lastSentZ = z;
        }

        MovementPacket firstPacket() {
            millis += 50;
            return new MovementPacket(true, s.x, s.y, s.z, true, in.yaw, in.pitch, s.onGround, millis);
        }

        MovementPacket tick() {
            region.load(world, s.x - 3, s.y - 3, s.z - 3, s.x + 3, s.y + 4, s.z + 3);
            physics.tick(s, in, env, region);
            cheat.accept(s);
            millis += 50;
            double dx = s.x - lastSentX;
            double dy = s.y - lastSentY;
            double dz = s.z - lastSentZ;
            boolean ground = spoofGround != null ? spoofGround : s.onGround;
            if (dx * dx + dy * dy + dz * dz > idleThreshold * idleThreshold) {
                lastSentX = s.x;
                lastSentY = s.y;
                lastSentZ = s.z;
                return new MovementPacket(true, s.x, s.y, s.z, true, in.yaw, in.pitch, ground, millis);
            }
            return new MovementPacket(false, 0, 0, 0, true, in.yaw, in.pitch, ground, millis);
        }
    }

    private final List<PredictionResult> results = new ArrayList<>();
    private long tick;

    private MovementTracker trackerFor(Client client) {
        MovementTracker tracker = new MovementTracker(0);
        tracker.onMovement(client.firstPacket(), client.world, NO_ENTITIES, tick);
        return tracker;
    }

    private void run(MovementTracker tracker, Client client, int ticks) {
        for (int i = 0; i < ticks; i++) {
            tick++;
            tracker.sampleServer(false, 0, tick, client.in.flying, client.in.gliding, client.in.rockets);
            tracker.onSprint(client.in.sprint);
            tracker.onSneak(client.in.shift);
            tracker.onFlying(client.in.flying);
            results.add(tracker.onMovement(client.tick(), client.world, NO_ENTITIES, tick));
        }
    }

    private int transaction = 1000;

    /** The server changes the environment and the client acknowledges it. */
    private void setEnvironment(MovementTracker tracker, Client client, PhysicsEnvironment env) {
        client.env = env;
        int id = transaction++;
        tracker.pushEnvironment(env, id);
        tracker.onPong(id);
    }

    /** Arena with a 3-deep pool at x 4..10, z -4..-1 (floor at 60) and a lava pit at x -10..-6. */
    private static TestWorld waterWorld() {
        TestWorld world = new TestWorld().floor(63, -20, 20, BlockKind.DEFAULT);
        for (int x = 4; x <= 10; x++) {
            for (int z = -4; z <= -1; z++) {
                for (int y = 60; y <= 63; y++) {
                    world.set(x, y, z, y == 60 ? BlockKind.DEFAULT : BlockKind.fluid(BlockKind.Fluid.WATER, 8, false),
                        y == 60 ? TestWorld.FULL : TestWorld.NONE);
                }
            }
        }
        for (int x = -10; x <= -6; x++) {
            for (int z = -4; z <= -1; z++) {
                world.set(x, 63, z, BlockKind.fluid(BlockKind.Fluid.LAVA, 8, false), TestWorld.NONE);
                world.set(x, 62, z, BlockKind.DEFAULT, TestWorld.FULL);
            }
        }
        return world;
    }

    private void script(MovementTracker tracker, Client client, int[][] steps) {
        for (int[] step : steps) {
            client.in.forward = step[0];
            client.in.strafe = step[1];
            client.in.jump = step[2] == 1;
            client.in.sprint = step[3] == 1;
            client.in.shift = step[4] == 1;
            client.in.crouchPose = step[4] == 1;
            client.in.yaw = step[5] + 0.37F;
            run(tracker, client, step[6]);
        }
    }

    private String firstFailure() {
        return results.stream().filter(PredictionResult::failed).findFirst().map(Object::toString).orElse("none");
    }

    @Test
    void legitimateWaterAndLavaNeverFail() {
        Client client = new Client(waterWorld(), 7.5, 64, 2.5);
        MovementTracker tracker = trackerFor(client);
        script(tracker, client, new int[][] {
            // forward, strafe, jump, sprint, sneak, yaw, ticks
            {1, 0, 0, 0, 0, 180, 25},   // walk north into the pool
            {0, 0, 0, 0, 0, 180, 30},   // sink
            {1, 0, 1, 0, 0, 90, 30},    // swim west, holding jump
            {0, 1, 1, 0, 0, 0, 20},
            {1, 0, 1, 0, 0, 0, 40},     // swim south and climb out onto the edge
            {1, 0, 0, 0, 0, 90, 80},    // walk west to the lava
            {1, 0, 1, 0, 0, 180, 30},   // wade into lava, jumping
            {-1, 0, 1, 0, 0, 180, 30},
        });
        assertEquals(0, failures(), this::firstFailure);
        assertTrue(results.stream().filter(PredictionResult::judged).count() > 250);
    }

    @Test
    void jesusIsCaught() {
        Client client = new Client(waterWorld(), 7.5, 64, 2.5);
        MovementTracker tracker = trackerFor(client);
        client.in.forward = 1;
        client.in.yaw = 180;
        run(tracker, client, 8);
        results.clear();
        // Walk on the water surface: never sink.
        client.cheat = s -> {
            if (s.inWater) {
                s.y = 64;
                s.vy = 0;
                s.onGround = true;
            }
        };
        run(tracker, client, 30);
        assertTrue(failures() >= 5, "failures=" + failures());
    }

    @Test
    void legitimateCreativeFlightNeverFails() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        setEnvironment(tracker, client, PhysicsEnvironment.VANILLA.withFlight(true, 0.05F));
        run(tracker, client, 5);
        client.in.flying = true;
        script(tracker, client, new int[][] {
            {0, 0, 1, 0, 0, 0, 20},     // rise
            {1, 0, 0, 1, 0, 30, 40},    // sprint-fly
            {1, 1, 0, 0, 1, 120, 30},   // descend while strafing
            {0, 0, 0, 0, 0, 120, 30},   // hover
        });
        assertEquals(0, failures(), this::firstFailure);
    }

    @Test
    void flyingWithoutPermissionIsCaught() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        run(tracker, client, 5);
        results.clear();
        // The client flies, but the server never allowed it.
        client.env = PhysicsEnvironment.VANILLA.withFlight(true, 0.05F);
        client.in.flying = true;
        client.in.jump = true;
        for (int i = 0; i < 20; i++) {
            tick++;
            tracker.sampleServer(false, 0, tick, false, false, 0);
            tracker.onFlying(true);
            results.add(tracker.onMovement(client.tick(), client.world, NO_ENTITIES, tick));
        }
        assertTrue(failures() >= 10, "failures=" + failures());
        assertTrue(results.stream().anyMatch(r -> "fly".equals(r.diagnosis())), this::firstFailure);
    }

    @Test
    void legitimateElytraWithRocketsNeverFails() {
        TestWorld world = new TestWorld().floor(63, -20, 20, BlockKind.DEFAULT);
        Client client = new Client(world, 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        setEnvironment(tracker, client, PhysicsEnvironment.VANILLA.withGlide(true));
        client.in.forward = 1;
        client.in.jump = true;
        run(tracker, client, 3);
        // Start gliding near the top of the jump, fire a rocket, glide.
        client.in.jump = false;
        client.in.gliding = true;
        client.in.lyingPose = true;
        tracker.onStartGliding(tick);
        client.in.pitch = -30;
        client.in.rockets = 1;
        run(tracker, client, 25);
        client.in.rockets = 0;
        client.in.pitch = 15;
        // Keep the glide over the floor area.
        client.cheat = s -> {
        };
        run(tracker, client, 15);
        assertEquals(0, failures(), this::firstFailure);
    }

    @Test
    void elytraSpeedIsCaught() {
        Client client = new Client(new TestWorld().floor(63, -20, 20, BlockKind.DEFAULT), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        setEnvironment(tracker, client, PhysicsEnvironment.VANILLA.withGlide(true));
        client.in.jump = true;
        run(tracker, client, 3);
        client.in.jump = false;
        client.in.gliding = true;
        client.in.lyingPose = true;
        tracker.onStartGliding(tick);
        run(tracker, client, 5);
        results.clear();
        // Boost along the look every tick without rockets.
        client.cheat = s -> s.z += 0.2;
        run(tracker, client, 10);
        assertTrue(failures() >= 8, "failures=" + failures());
    }

    private static TestWorld arena() {
        TestWorld world = new TestWorld().floor(63, -20, 20, BlockKind.DEFAULT);
        // A wall to run into, a slab step and an ice patch.
        for (int x = -20; x <= 20; x++) {
            world.solid(x, 64, 12);
            world.solid(x, 65, 12);
            world.set(x, 64, -6, BlockKind.DEFAULT, TestWorld.BOTTOM_SLAB);
        }
        for (int x = 4; x <= 10; x++) {
            for (int z = 0; z <= 6; z++) {
                world.set(x, 63, z, BlockKind.friction(0.98F), TestWorld.FULL);
            }
        }
        return world;
    }

    private long failures() {
        return results.stream().filter(PredictionResult::failed).count();
    }

    @Test
    void legitimateMovementNeverFails() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        // Walk, sprint, sprint-jump, strafe, sneak, turn, stand still, run into the wall and over the slab.
        int[][] script = {
            // forward, strafe, jump, sprint, sneak, yaw, ticks
            {1, 0, 0, 0, 0, 0, 20},
            {1, 0, 0, 1, 0, 0, 20},
            {1, 0, 1, 1, 0, 15, 40},
            {0, 1, 0, 0, 0, 90, 20},
            {1, -1, 1, 0, 0, 45, 30},
            {1, 0, 0, 0, 1, 180, 25},
            {0, 0, 0, 0, 0, 180, 40},
            {-1, 0, 1, 0, 0, 0, 30},
            {1, 0, 1, 1, 0, 0, 60},
            {1, 0, 0, 1, 0, 180, 80},
            {0, 0, 1, 0, 0, 270, 30},
        };
        for (int[] step : script) {
            client.in.forward = step[0];
            client.in.strafe = step[1];
            client.in.jump = step[2] == 1;
            client.in.sprint = step[3] == 1;
            client.in.shift = step[4] == 1;
            client.in.crouchPose = step[4] == 1;
            client.in.yaw = step[5] + 0.37F;
            run(tracker, client, step[6]);
        }
        assertEquals(0, failures(), () -> results.stream().filter(PredictionResult::failed).findFirst().toString());
        java.util.Map<String, Long> skips = new java.util.TreeMap<>();
        results.forEach(r -> skips.merge(String.valueOf(r.skipReason()), 1L, Long::sum));
        assertTrue(results.stream().filter(PredictionResult::judged).count() > 380, skips::toString);
    }

    @Test
    void speedIsCaught() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        client.in.forward = 1;
        client.in.sprint = true;
        run(tracker, client, 10);
        results.clear();
        // 5% faster than vanilla
        client.cheat = s -> s.z += 0.014;
        run(tracker, client, 10);
        assertEquals(10, failures());
        assertEquals("speed", results.get(results.size() - 1).diagnosis());
    }

    @Test
    void flyIsCaught() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        client.in.jump = true;
        run(tracker, client, 5);
        results.clear();
        // Hover: no gravity once in the air.
        client.in.jump = false;
        client.cheat = s -> s.vy = 0;
        run(tracker, client, 10);
        assertTrue(failures() >= 5, "failures=" + failures());
    }

    @Test
    void noFallGroundSpoofIsVisible() {
        TestWorld world = new TestWorld().floor(40, -5, 5, BlockKind.DEFAULT);
        Client client = new Client(world, 0.5, 60, 0.5);
        client.s.onGround = false;
        client.s.vy = 0;
        MovementTracker tracker = trackerFor(client);
        client.spoofGround = true;
        run(tracker, client, 10);
        PredictionResult last = results.get(results.size() - 1);
        assertTrue(last.judged());
        assertFalse(last.failed());
        assertTrue(last.clientOnGround());
        assertFalse(last.predictedOnGround());
        // What GroundSpoof needs to flag: a real fall with nothing under the feet.
        assertTrue(last.falling());
        assertFalse(last.groundBelow());
    }

    @Test
    void standingStillIsNeverAFall() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        // Idle and turning around: rotation-only packets, no position.
        for (int i = 0; i < 60; i++) {
            client.in.yaw = i * 3.0F;
            run(tracker, client, 1);
        }
        for (PredictionResult result : results.subList(5, results.size())) {
            assertTrue(result.groundBelow(), result::toString);
            assertFalse(result.falling(), result::toString);
        }
    }

    @Test
    void knockbackIsAcceptedOnlyOnceReceived() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        run(tracker, client, 10);

        // Server sends knockback; two client ticks pass before it arrives.
        tracker.onVelocity(0.0, 0.36, -0.4, 77);
        run(tracker, client, 2);
        client.s.vx = 0.0;
        client.s.vy = 0.36;
        client.s.vz = -0.4;
        tracker.onPong(77);
        run(tracker, client, 20);
        assertEquals(0, failures());
    }

    @Test
    void antiKnockbackIsCaught() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        run(tracker, client, 10);
        results.clear();
        tracker.onVelocity(0.0, 0.36, -0.4, 78);
        tracker.onPong(78);
        // The client answers the ping but ignores the knockback.
        run(tracker, client, 3);
        assertTrue(failures() >= 1);
    }

    @Test
    void noSlowIsCaught() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        client.in.forward = 1;
        for (int i = 0; i < 20; i++) {
            tick++;
            tracker.sampleServer(true, 0, tick);
            tracker.onMovement(client.tick(), client.world, NO_ENTITIES, tick);
        }
        // Eating the whole time, but moving at full walking speed.
        for (int i = 0; i < 10; i++) {
            tick++;
            tracker.sampleServer(true, 0, tick);
            results.add(tracker.onMovement(client.tick(), client.world, NO_ENTITIES, tick));
        }
        assertEquals(10, failures());
        assertEquals("noslow", results.get(results.size() - 1).diagnosis());
    }

    @Test
    void legacyIdleClientIsLearnedWithoutFlags() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        client.idleThreshold = 0.03;
        MovementTracker tracker = trackerFor(client);
        // Walk and stop repeatedly: while slowing down the client moves less than 0.03 and sends no position.
        for (int i = 0; i < 6; i++) {
            client.in.forward = 1;
            run(tracker, client, 15);
            client.in.forward = 0;
            run(tracker, client, 15);
        }
        assertEquals(0, failures(), () -> results.stream().filter(PredictionResult::failed).findFirst().toString());
        assertTrue((tracker.model() & MovementInput.Model.LEGACY_IDLE) != 0, "model=" + tracker.model());
    }

    @Test
    void flyingRightAfterASetbackIsJudgedAtOnce() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        run(tracker, client, 10);

        // VectorGuard sets the player back; the client confirms and echoes the position.
        tracker.onTeleport(7, 0.5, 64, 0.5, false, false, false, 0, 0, 0);
        tracker.expectOwnSetback();
        tracker.onTeleportConfirm(7);
        client.s.vx = 0;
        client.s.vy = 0;
        client.s.vz = 0;
        tick++;
        results.add(tracker.onMovement(client.firstPacket(), client.world, NO_ENTITIES, tick));
        results.clear();

        // The very next tick the fly hack lifts the player again.
        client.cheat = s -> {
            s.y += 0.4;
            s.vy = 0;
        };
        run(tracker, client, 1);
        PredictionResult first = results.get(0);
        assertTrue(first.judged(), first::toString);
        assertTrue(first.failed(), first::toString);
    }

    @Test
    void standingStillAfterASetbackIsNotFlagged() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        run(tracker, client, 10);
        tracker.onTeleport(8, 0.5, 64, 0.5, false, false, false, 0, 0, 0);
        tracker.expectOwnSetback();
        tracker.onTeleportConfirm(8);
        tick++;
        tracker.onMovement(client.firstPacket(), client.world, NO_ENTITIES, tick);
        results.clear();
        run(tracker, client, 20);
        client.in.forward = 1;
        run(tracker, client, 20);
        assertEquals(0, failures(), this::firstFailure);
    }

    @Test
    void enderPearlKeepsItsVelocityWithoutFlags() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        client.in.forward = 1;
        client.in.sprint = true;
        run(tracker, client, 15);

        // An ender pearl lands: the player is moved, and keeps the velocity it had (relative delta),
        // while the teleport packet itself carries no velocity.
        tracker.onTeleport(9, 3.5, 66, 3.5, false, false, false, 0, 0, 0);
        tracker.onTeleportConfirm(9);
        client.s.x = 3.5;
        client.s.y = 66;
        client.s.z = 3.5;
        client.s.onGround = false;
        client.lastSentX = 3.5;
        client.lastSentY = 66;
        client.lastSentZ = 3.5;
        tick++;
        tracker.onMovement(client.firstPacket(), client.world, NO_ENTITIES, tick);
        results.clear();
        run(tracker, client, 30);
        assertEquals(0, failures(), this::firstFailure);
    }

    @Test
    void searchStopsEarlyForTheLikelyInput() {
        Client client = new Client(arena(), 0.5, 64, 0.5);
        MovementTracker tracker = trackerFor(client);
        client.in.forward = 1;
        run(tracker, client, 40);
        double average = results.stream().skip(5).mapToInt(PredictionResult::simulations).average().orElse(0);
        assertTrue(average < 2.0, "average simulations per packet " + average);
    }
}
