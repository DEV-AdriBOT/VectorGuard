package dev.vectorguard.movement;

import dev.vectorguard.movement.physics.MovementInput;
import dev.vectorguard.movement.physics.PhysicsEnvironment;
import dev.vectorguard.movement.physics.PhysicsWorld;
import dev.vectorguard.movement.physics.PlayerPhysics;
import dev.vectorguard.movement.physics.PlayerState;
import dev.vectorguard.movement.physics.Region;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Predicts one player's movement, packet by packet.
 *
 * For every movement packet the tracker simulates the client's tick for each input the player
 * could have pressed and keeps the prediction closest to the reported position. A legitimate
 * client matches one of them to within floating-point noise; a speed, fly, step, jesus, no-slow,
 * strafe or anti-knockback cheat matches none.
 *
 * Lag compensation: anything the server changes about the player's movement (knockback,
 * explosions, attributes, effects, abilities, teleports) reaches the client one round trip later,
 * so the tracker sends a transaction (ping) behind each change and accepts both the old and the new
 * state until the client has answered it.
 *
 * Speed: the blocks around the player are read once per packet into a {@link Region}; the
 * candidates are ordered so the likely input (the client's own input packet on 1.21.2+, else the
 * last tick's input) is tried first and the search stops at an exact match. Fallback variants
 * (state desyncs, client-version differences) only run when that fails.
 *
 * Main thread only.
 */
public final class MovementTracker {

    /** Thresholds; see config.yml under checks.movement.prediction. */
    public record Settings(double threshold, int graceTicks, double exactMatch) {
        public static final Settings DEFAULT = new Settings(1.0E-3D, 3, 1.0E-6D);
    }

    /** Facts only the server side can supply, asked for lazily when a prediction fails. */
    public interface Probe {
        /** Entities the player can collide with or be pushed by (boats, shulkers, other players). */
        boolean hasCollidableEntitiesNear(double x, double y, double z);
    }

    private static final double IDLE_MOVE = 2.0E-4D;
    private static final double ENTITY_PUSH = 0.1D;

    private static final class PendingVelocity {
        final double x;
        final double y;
        final double z;
        final boolean explosion;
        final int transactionId;
        boolean acknowledged;

        PendingVelocity(double x, double y, double z, boolean explosion, int transactionId) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.explosion = explosion;
            this.transactionId = transactionId;
        }
    }

    private record PendingEnvironment(PhysicsEnvironment environment, int transactionId) {
    }

    private record PendingTeleport(int teleportId, double x, double y, double z,
                                   boolean relX, boolean relY, boolean relZ,
                                   double vx, double vy, double vz) {
    }

    private record UncertainBlock(int x, int y, int z, long untilTick) {
    }

    /** One way the tick could have started: the start velocity and environment. */
    private record Start(double vx, double vy, double vz, PhysicsEnvironment env, int velocitiesUsed, int envIndex) {
    }

    private Settings settings = Settings.DEFAULT;
    private final PlayerPhysics physics = new PlayerPhysics();
    private final Region region = new Region();

    private final PlayerState state = new PlayerState();
    private final PlayerState sim = new PlayerState();
    private final PlayerState best = new PlayerState();
    private final MovementInput template = new MovementInput();
    private final MovementInput input = new MovementInput();
    private final MovementInput bestInput = new MovementInput();
    private Start bestStart;
    private double bestMetric;
    private int simulations;

    private boolean synced;
    private boolean lastSkipped;
    private boolean afterTeleport;
    private boolean ownSetbackPending;
    private int packetsSinceSync;
    private int grace;
    private double uncertainty;
    private float yaw;
    private float pitch;
    private double lastReportedX;
    private double lastReportedY;
    private double lastReportedZ;
    private long lastPacketMillis;

    // Client claims, in packet order
    private boolean sprintClaim;
    private boolean shiftClaim;
    private boolean flyingClaim;
    private boolean hintValid;
    private int hintForward;
    private int hintStrafe;
    private boolean hintJump;
    private int attacksSinceMove;
    private boolean glideClaim;
    private long glideClaimTick = -1_000_000L;

    // The chosen prediction of the last tick
    private int lastForward;
    private int lastStrafe;
    private boolean lastJump;
    private boolean lastShift;
    private boolean lastSwimming;
    private boolean lastLying;
    private boolean lastFlying;
    private boolean lastGliding;

    // Server facts, sampled every tick
    private boolean serverUsingItem;
    private long usingChangedTick = -1_000_000L;
    private boolean serverFlying;
    private boolean serverGliding;
    private int serverRockets;
    private int pingTicks;

    private int model;
    private int modelVotes;

    private PhysicsEnvironment confirmedEnv = PhysicsEnvironment.VANILLA;
    private final List<PendingEnvironment> pendingEnvs = new ArrayList<>();
    private final ArrayDeque<PendingVelocity> velocities = new ArrayDeque<>();
    private final ArrayDeque<PendingTeleport> teleports = new ArrayDeque<>();
    private PendingTeleport confirmedTeleport;
    private final ArrayDeque<UncertainBlock> uncertainBlocks = new ArrayDeque<>();

    private boolean hasSafePosition;
    private double safeX;
    private double safeY;
    private double safeZ;

    public MovementTracker(int initialModel) {
        this.model = initialModel;
    }

    public void setSettings(Settings settings) {
        this.settings = settings;
    }

    // ------------------------------------------------------------------ inputs from the bridge

    public void onSprint(boolean sprinting) {
        sprintClaim = sprinting;
    }

    public void onSneak(boolean sneaking) {
        shiftClaim = sneaking;
    }

    /** Client abilities packet: the player toggled creative flight. */
    public void onFlying(boolean flying) {
        flyingClaim = flying;
    }

    /** 1.21.2+ input packet: the keys the client holds. Used to order candidates and as the sneak state. */
    public void onInput(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean shift) {
        hintValid = true;
        hintForward = (forward ? 1 : 0) - (backward ? 1 : 0);
        hintStrafe = (left ? 1 : 0) - (right ? 1 : 0);
        hintJump = jump;
        shiftClaim = shift;
    }

    public void onAttack() {
        attacksSinceMove++;
    }

    public void onStartGliding(long tick) {
        glideClaim = true;
        glideClaimTick = tick;
    }

    public void onVelocity(double x, double y, double z, int transactionId) {
        velocities.add(new PendingVelocity(x, y, z, false, transactionId));
    }

    public void onExplosion(double x, double y, double z, int transactionId) {
        velocities.add(new PendingVelocity(x, y, z, true, transactionId));
    }

    public void onTeleport(int teleportId, double x, double y, double z, boolean relX, boolean relY, boolean relZ,
                           double vx, double vy, double vz) {
        teleports.add(new PendingTeleport(teleportId, x, y, z, relX, relY, relZ, vx, vy, vz));
    }

    public void onTeleportConfirm(int teleportId) {
        while (!teleports.isEmpty()) {
            PendingTeleport teleport = teleports.poll();
            if (teleport.teleportId() == teleportId) {
                confirmedTeleport = teleport;
                return;
            }
        }
    }

    /** A block the client may see differently from the server until about {@code untilTick}. */
    public void markUncertainBlock(int x, int y, int z, long untilTick) {
        if (uncertainBlocks.size() > 256) {
            uncertainBlocks.poll();
        }
        uncertainBlocks.add(new UncertainBlock(x, y, z, untilTick));
    }

    public void onPong(int transactionId) {
        for (PendingVelocity velocity : velocities) {
            if (velocity.transactionId == transactionId) {
                velocity.acknowledged = true;
            }
        }
        for (int i = 0; i < pendingEnvs.size(); i++) {
            if (pendingEnvs.get(i).transactionId() == transactionId) {
                confirmedEnv = pendingEnvs.get(i).environment();
                pendingEnvs.subList(0, i + 1).clear();
                return;
            }
        }
    }

    /** The newest environment, confirmed or not: compared against every tick's sample. */
    public PhysicsEnvironment latestEnvironment() {
        return pendingEnvs.isEmpty() ? confirmedEnv : pendingEnvs.get(pendingEnvs.size() - 1).environment();
    }

    public void pushEnvironment(PhysicsEnvironment environment, int transactionId) {
        if (pendingEnvs.size() >= 8) {
            // A client that stops answering pings: keep the newest states only.
            confirmedEnv = pendingEnvs.remove(0).environment();
        }
        pendingEnvs.add(new PendingEnvironment(environment, transactionId));
    }

    /** Called once per server tick with what the server knows. */
    public void sampleServer(boolean usingItem, int pingMillis, long tick, boolean flying, boolean gliding, int rockets) {
        if (usingItem != serverUsingItem) {
            serverUsingItem = usingItem;
            usingChangedTick = tick;
        }
        serverFlying = flying;
        serverGliding = gliding;
        serverRockets = rockets;
        pingTicks = Math.max(0, (pingMillis + 49) / 50);
        while (!uncertainBlocks.isEmpty() && uncertainBlocks.peek().untilTick() < tick) {
            uncertainBlocks.poll();
        }
        if (glideClaim && tick - glideClaimTick > pingTicks + 10L && !gliding) {
            glideClaim = false;
        }
    }

    public void sampleServer(boolean usingItem, int pingMillis, long tick) {
        sampleServer(usingItem, pingMillis, tick, false, false, 0);
    }

    /** Teleport, respawn, world change: the next position packet starts a fresh track. */
    public void reset() {
        synced = false;
        velocities.clear();
        teleports.clear();
        confirmedTeleport = null;
        uncertainBlocks.clear();
        hasSafePosition = false;
        attacksSinceMove = 0;
    }

    public boolean hasSafePosition() {
        return hasSafePosition;
    }

    public double safeX() { return safeX; }
    public double safeY() { return safeY; }
    public double safeZ() { return safeZ; }

    public int model() {
        return model;
    }

    /** Crouching pose and lying pose (swimming/gliding/crawling) of the last tick, for the eye height. */
    public boolean crouching() {
        return lastShift;
    }

    public boolean lying() {
        return lastLying;
    }

    /** The engine is synced and vouching for its state (no teleport, grace or unsupported state). */
    public boolean isJudging() {
        return synced && grace == 0 && teleports.isEmpty() && confirmedTeleport == null && !lastSkipped;
    }

    public double x() { return state.x; }
    public double y() { return state.y; }
    public double z() { return state.z; }

    public double fallDistance() {
        return state.fallDistance;
    }

    /** Vanilla only lands a critical hit while falling and off the ground. */
    public boolean couldCrit() {
        return state.fallDistance > 0.0D && !state.onGround && !state.inWater && !state.inLava;
    }

    /** The teleport just sent is VectorGuard's own setback, with zero velocity. */
    public void expectOwnSetback() {
        ownSetbackPending = true;
    }

    /** A teleport is on its way to the client or was just confirmed: positions are about to jump. */
    public boolean isTeleporting() {
        return !teleports.isEmpty() || confirmedTeleport != null || grace > 0;
    }

    /** Whether the client may currently see this block differently from the server. */
    public boolean isUncertainBlock(int x, int y, int z, long tick) {
        for (UncertainBlock block : uncertainBlocks) {
            if (block.x() == x && block.y() == y && block.z() == z && block.untilTick() >= tick) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ prediction

    public PredictionResult onMovement(MovementPacket p, PhysicsWorld world, Probe probe, long tick) {
        long start = System.nanoTime();
        try {
            PredictionResult result = predict(p, world, probe, tick, start);
            lastSkipped = result.skipReason() != null && !result.skipReason().equals("grace") && !result.skipReason().equals("desync");
            return result;
        } finally {
            attacksSinceMove = 0;
            lastPacketMillis = p.receivedMillis();
        }
    }

    private PredictionResult predict(MovementPacket p, PhysicsWorld world, Probe probe, long tick, long startNanos) {
        if (p.hasRotation()) {
            yaw = p.yaw();
            pitch = p.pitch();
        }

        // Movement sent before the client saw a teleport belongs to the old position.
        if (!teleports.isEmpty()) {
            return PredictionResult.skipped("teleport-pending", p.onGround());
        }
        if (confirmedTeleport != null) {
            if (!p.hasPosition()) {
                return PredictionResult.skipped("teleport-pending", p.onGround());
            }
            PendingTeleport teleport = confirmedTeleport;
            confirmedTeleport = null;
            resync(p, teleport.vx(), teleport.vy(), teleport.vz());
            // After our own setback the velocity is known exactly (we sent zero), so judging resumes at
            // once: a grace period there would let a fly cheat move, visibly to others, between
            // setbacks. Only the ground state is unknown; the first tick tries both. Other teleports
            // (ender pearls, /tp, other plugins) may keep the player's velocity, which is unknown here,
            // so they keep the normal grace while the velocity is learned.
            if (ownSetbackPending) {
                ownSetbackPending = false;
                grace = 0;
                afterTeleport = true;
            }
            return PredictionResult.skipped("teleport", p.onGround());
        }

        if (!synced) {
            if (p.hasPosition()) {
                resync(p, 0.0D, 0.0D, 0.0D);
            }
            return PredictionResult.skipped("sync", p.onGround());
        }

        String unsupported = unsupportedReason();
        if (unsupported != null) {
            follow(p);
            return PredictionResult.skipped(unsupported, p.onGround());
        }

        List<Start> starts = buildStarts();
        double reach = 0.0D;
        boolean mayFly = false;
        boolean canGlide = false;
        for (Start s : starts) {
            reach = Math.max(reach, Math.max(Math.abs(s.vx()), Math.max(Math.abs(s.vy()), Math.abs(s.vz()))));
            mayFly |= s.env().mayFly();
            canGlide |= s.env().canGlide();
        }
        PhysicsEnvironment env = starts.get(0).env();
        double half = env.width() / 2.0D;
        double height = env.height(false);
        double margin = reach + 2.0D;
        double targetX = p.hasPosition() ? p.x() : state.x;
        double targetY = p.hasPosition() ? p.y() : state.y;
        double targetZ = p.hasPosition() ? p.z() : state.z;
        region.load(world,
            Math.min(state.x, targetX) - half - margin, Math.min(state.y, targetY) - margin, Math.min(state.z, targetZ) - half - margin,
            Math.max(state.x, targetX) + half + margin, Math.max(state.y, targetY) + height + margin, Math.max(state.z, targetZ) + half + margin);
        if (!region.isLoaded()) {
            follow(p);
            return PredictionResult.skipped("unloaded", p.onGround());
        }
        // Only blocks the hitbox touches on its way matter.
        double touch = 0.05D;
        if (region.touchesUnsupported(
            Math.min(state.x, targetX) - half - touch, Math.min(state.y, targetY) - touch, Math.min(state.z, targetZ) - half - touch,
            Math.max(state.x, targetX) + half + touch, Math.max(state.y, targetY) + height + touch, Math.max(state.z, targetZ) + half + touch)) {
            follow(p);
            return PredictionResult.skipped("block", p.onGround());
        }

        bestMetric = Double.MAX_VALUE;
        bestStart = null;
        simulations = 0;
        packetsSinceSync++;

        // Pass 1: the states the client claims (or most likely has), every input.
        claimedTemplate(tick, mayFly, canGlide);
        search(p, starts);

        // Pass 2: desyncs a legitimate client can have, tried only when pass 1 found nothing close.
        if (bestMetric > settings.exactMatch()) {
            boolean idleGap = p.receivedMillis() - lastPacketMillis > 75L;
            variant(p, starts, tick, mayFly, canGlide, t -> t.sprint = !t.sprint);
            variant(p, starts, tick, mayFly, canGlide, t -> {
                t.shift = !t.shift;
                t.crouchPose = t.shift && !t.lyingPose;
            });
            variant(p, starts, tick, mayFly, canGlide, t -> t.crouchPose = !t.crouchPose);
            variant(p, starts, tick, mayFly, canGlide, t -> t.lyingPose = !t.lyingPose);
            if (usingItemUncertain(tick)) {
                variant(p, starts, tick, mayFly, canGlide, t -> t.usingItem = !t.usingItem);
            }
            if (idleGap || state.noJumpDelay > 0) {
                variant(p, starts, tick, mayFly, canGlide, t -> t.ignoreJumpDelay = true);
            }
            if (mayFly || lastFlying) {
                variant(p, starts, tick, mayFly, canGlide, t -> t.flying = !t.flying);
            }
            if (canGlide || lastGliding) {
                variant(p, starts, tick, mayFly, canGlide, t -> t.gliding = !t.gliding);
                variant(p, starts, tick, mayFly, canGlide, t -> t.rockets = t.rockets + 1);
                if (template.rockets > 0) {
                    variant(p, starts, tick, mayFly, canGlide, t -> t.rockets = t.rockets - 1);
                }
            }
            if (state.inWater || lastSwimming) {
                variant(p, starts, tick, mayFly, canGlide, t -> {
                    t.swimming = !t.swimming;
                    t.lyingPose = t.swimming || t.gliding;
                });
            }
            // Client-version differences (including clients translated by ViaVersion or ViaFabricPlus),
            // one at a time; a difference that keeps explaining the movement better is adopted.
            int metricModel = bestInput.model;
            double metricBefore = bestMetric;
            for (int bit : MovementInput.Model.LEARNABLE) {
                if (bestMetric <= settings.exactMatch()) {
                    break;
                }
                variant(p, starts, tick, mayFly, canGlide, t -> t.model ^= bit);
            }
            learnModel(metricModel, metricBefore);
        }

        // First tick after a teleport: the client may or may not still count as on the ground.
        if (afterTeleport) {
            afterTeleport = false;
            if (bestMetric > settings.exactMatch()) {
                state.onGround = !state.onGround;
                claimedTemplate(tick, mayFly, canGlide);
                search(p, starts);
            }
        }

        double offset;
        double dx;
        double dy;
        double dz;
        if (p.hasPosition()) {
            dx = p.x() - best.x;
            dy = p.y() - best.y;
            dz = p.z() - best.z;
            offset = Math.sqrt(dx * dx + dy * dy + dz * dz);
        } else {
            dx = 0.0D;
            dy = 0.0D;
            dz = 0.0D;
            offset = bestMetric;
        }

        double tolerance = settings.threshold() + uncertainty;
        String skip = null;
        String diagnosis = null;
        if (offset > tolerance && grace > 0) {
            skip = "grace";
        } else if (offset > tolerance) {
            // Other entities push by at most a few hundredths of a block per tick: tolerance, not a free pass.
            if (probe.hasCollidableEntitiesNear(state.x, state.y, state.z)) {
                tolerance += ENTITY_PUSH;
            }
            if (offset > tolerance) {
                // A block the client sees differently can explain a step or a fall, not flight across the map.
                if (offset < 1.5D && nearUncertainBlock(tick)) {
                    skip = "desync";
                } else {
                    diagnosis = diagnose(p, starts, tick, mayFly, canGlide, dx, dy, dz);
                }
            }
        }

        double horizontal = horizontalOffset(p, dx, dz);
        double landedFall = best.landedFallDistance;
        boolean settling = grace > 0;
        boolean falling = best.y - state.y < -1.0E-4D;
        double feetX = p.hasPosition() ? p.x() : best.x;
        double feetY = p.hasPosition() ? p.y() : best.y;
        double feetZ = p.hasPosition() ? p.z() : best.z;
        boolean groundBelow = region.boxes().anyIntersects(feetX - half, feetY - 0.03D, feetZ - half,
            feetX + half, feetY + 1.0E-6D, feetZ + half);
        String trace = "";
        if (offset > tolerance) {
            trace = String.format(java.util.Locale.ROOT,
                "moved=%.4f,%.4f,%.4f predicted=%.4f,%.4f,%.4f startV=%.4f,%.4f,%.4f sinceSync=%d",
                feetX - state.x, feetY - state.y, feetZ - state.z,
                best.x - state.x, best.y - state.y, best.z - state.z,
                bestStart == null ? 0.0D : bestStart.vx(), bestStart == null ? 0.0D : bestStart.vy(),
                bestStart == null ? 0.0D : bestStart.vz(), packetsSinceSync);
        }
        commit(p, skip != null, offset > tolerance);
        long nanos = System.nanoTime() - startNanos;
        return new PredictionResult(skip == null, offset, horizontal, dy, tolerance, p.hasPosition(),
            p.onGround(), best.onGround, bestInput.describe(), diagnosis, skip, simulations, nanos, landedFall,
            settling, groundBelow, falling, trace);
    }

    /** The states the client most likely had this tick. */
    private void claimedTemplate(long tick, boolean mayFly, boolean canGlide) {
        MovementInput t = template;
        t.forward = 0;
        t.strafe = 0;
        t.jump = false;
        t.yaw = yaw;
        t.pitch = pitch;
        t.model = model;
        t.ignoreJumpDelay = false;
        t.usingItem = serverUsingItem;
        t.flying = mayFly && (flyingClaim || serverFlying);
        t.gliding = !t.flying && canGlide && (serverGliding || glideClaim);
        t.rockets = t.gliding ? serverRockets : 0;
        // Sprint-swimming: sprinting in water, kept while still in water once started.
        t.swimming = !t.flying && sprintClaim && state.inWater && (lastSwimming || state.waterHeight > 1.5D);
        t.sprint = sprintClaim;
        t.shift = shiftClaim;
        t.lyingPose = lastLying;
        t.crouchPose = lastShift && !lastLying && !lastFlying;
    }

    private interface Change {
        void apply(MovementInput template);
    }

    /** Searches every input with one change to the claimed states. */
    private void variant(MovementPacket p, List<Start> starts, long tick, boolean mayFly, boolean canGlide, Change change) {
        if (bestMetric <= settings.exactMatch()) {
            return;
        }
        claimedTemplate(tick, mayFly, canGlide);
        change.apply(template);
        if (template.rockets < 0) {
            return;
        }
        search(p, starts);
    }

    /** Positive when the client got further from its start than the prediction did. */
    private double horizontalOffset(MovementPacket p, double dx, double dz) {
        if (!p.hasPosition()) {
            return 0.0D;
        }
        double actual = Math.hypot(p.x() - state.x, p.z() - state.z);
        double predicted = Math.hypot(best.x - state.x, best.z - state.z);
        double magnitude = Math.hypot(dx, dz);
        return actual >= predicted ? magnitude : -magnitude;
    }

    /** All 9 directions with and without jump, the likely input first, for the current {@link #template}. */
    private void search(MovementPacket p, List<Start> starts) {
        boolean jumpMatters = state.onGround || template.flying || template.gliding || state.inWater || state.inLava
            || region.isClimbable((int) Math.floor(state.x), (int) Math.floor(state.y), (int) Math.floor(state.z));
        int firstForward = hintValid ? hintForward : lastForward;
        int firstStrafe = hintValid ? hintStrafe : lastStrafe;
        boolean firstJump = hintValid ? hintJump : lastJump;

        for (Start start : starts) {
            if (tryInput(p, start, firstForward, firstStrafe, firstJump)) {
                return;
            }
            for (int forward = 1; forward >= -1; forward--) {
                for (int strafe = 1; strafe >= -1; strafe--) {
                    for (int j = 0; j < 2; j++) {
                        boolean jump = j == 0 ? firstJump : !firstJump;
                        if (!jumpMatters && jump != firstJump) {
                            continue;
                        }
                        if (forward == firstForward && strafe == firstStrafe && jump == firstJump) {
                            continue;
                        }
                        if (tryInput(p, start, forward, strafe, jump)) {
                            return;
                        }
                    }
                }
            }
        }
    }

    /** Simulates one candidate; returns true when it matches exactly and the search can stop. */
    private boolean tryInput(MovementPacket p, Start start, int forward, int strafe, boolean jump) {
        input.copyFrom(template);
        // The client stops sprinting before moving when it has no forward input (swimming excepted).
        if (input.sprint && forward <= 0 && !input.swimming) {
            return false;
        }
        input.forward = forward;
        input.strafe = strafe;
        input.jump = jump;

        sim.copyFrom(state);
        sim.vx = start.vx();
        sim.vy = start.vy();
        sim.vz = start.vz();
        physics.tick(sim, input, start.env(), region);
        simulations++;

        double metric;
        if (p.hasPosition()) {
            double dx = p.x() - sim.x;
            double dy = p.y() - sim.y;
            double dz = p.z() - sim.z;
            metric = Math.sqrt(dx * dx + dy * dy + dz * dz);
        } else {
            // No position: the client moved less than the idle threshold from the last position it sent.
            double dx = lastReportedX - sim.x;
            double dy = lastReportedY - sim.y;
            double dz = lastReportedZ - sim.z;
            metric = Math.max(0.0D, Math.sqrt(dx * dx + dy * dy + dz * dz) - idleThreshold(input.model));
        }
        if (metric < bestMetric) {
            bestMetric = metric;
            best.copyFrom(sim);
            bestInput.copyFrom(input);
            bestStart = start;
        }
        return metric <= settings.exactMatch();
    }

    /** Velocity and environment combinations the tick may have started from; the most likely first. */
    private List<Start> buildStarts() {
        double vx = state.vx;
        double vy = state.vy;
        double vz = state.vz;

        // Velocity the client has acknowledged must have been applied by now.
        int forced = 0;
        for (PendingVelocity velocity : velocities) {
            if (!velocity.acknowledged) {
                break;
            }
            if (velocity.explosion) {
                vx += velocity.x;
                vy += velocity.y;
                vz += velocity.z;
            } else {
                vx = velocity.x;
                vy = velocity.y;
                vz = velocity.z;
            }
            forced++;
        }

        List<PhysicsEnvironment> envs = new ArrayList<>(1 + pendingEnvs.size());
        envs.add(confirmedEnv);
        for (PendingEnvironment pending : pendingEnvs) {
            envs.add(pending.environment());
        }

        List<Start> starts = new ArrayList<>(2);
        double ox = vx;
        double oy = vy;
        double oz = vz;
        Iterator<PendingVelocity> iterator = velocities.iterator();
        for (int i = 0; i < forced; i++) {
            iterator.next();
        }
        // Not yet acknowledged: the client may or may not have received it (prefixes in order).
        for (int k = 0; k <= 3; k++) {
            if (k > 0) {
                if (!iterator.hasNext()) {
                    break;
                }
                PendingVelocity velocity = iterator.next();
                if (velocity.explosion) {
                    ox += velocity.x;
                    oy += velocity.y;
                    oz += velocity.z;
                } else {
                    ox = velocity.x;
                    oy = velocity.y;
                    oz = velocity.z;
                }
            }
            // Attacking while sprinting slows the attacker to 0.6 before it moves, once per hit.
            double slow = 1.0D;
            for (int hits = 0; hits <= Math.min(attacksSinceMove, 2); hits++) {
                for (int e = 0; e < envs.size(); e++) {
                    starts.add(new Start(ox * slow, oy, oz * slow, envs.get(e), forced + k, e));
                }
                slow *= 0.6D;
            }
        }
        return starts;
    }

    /**
     * @param untrusted the prediction could not be vouched for (grace, desync)
     * @param failed    no legitimate prediction matched
     */
    private void commit(MovementPacket p, boolean untrusted, boolean failed) {
        // Drop the velocities and environments this prediction consumed.
        int used = bestStart == null ? 0 : bestStart.velocitiesUsed();
        for (int i = 0; i < used && !velocities.isEmpty(); i++) {
            velocities.poll();
        }
        if (bestStart != null && bestStart.envIndex() > 0) {
            confirmedEnv = bestStart.env();
            pendingEnvs.subList(0, bestStart.envIndex()).clear();
        }

        double predictedX = best.x;
        double predictedY = best.y;
        double predictedZ = best.z;
        state.copyFrom(best);
        state.landedFallDistance = 0.0D;
        lastForward = bestInput.forward;
        lastStrafe = bestInput.strafe;
        lastJump = bestInput.jump;
        lastShift = bestInput.shift && !bestInput.flying && !bestInput.swimming;
        lastSwimming = bestInput.swimming;
        lastLying = bestInput.swimming || bestInput.gliding;
        lastFlying = bestInput.flying;
        lastGliding = bestInput.gliding;

        if (p.hasPosition()) {
            state.x = p.x();
            state.y = p.y();
            state.z = p.z();
            lastReportedX = p.x();
            lastReportedY = p.y();
            lastReportedZ = p.z();
            uncertainty = 0.0D;

            // While regaining sync, or after a failed tick, fold the error back into the velocity: the
            // track follows the client's real velocity, so each tick's offset is only that tick's
            // illegal movement instead of piling up.
            if (grace > 0 || untrusted || failed) {
                if (!best.horizontalCollision) {
                    state.vx += (p.x() - predictedX) * best.lastFrictionMultiplier;
                    state.vz += (p.z() - predictedZ) * best.lastFrictionMultiplier;
                }
                if (!best.verticalCollision) {
                    state.vy += (p.y() - predictedY) * (double) 0.98F;
                }
                // The client's ground flag is only taken while resyncing; a cheat could claim ground to unlock jumps.
                if (grace > 0 || untrusted) {
                    state.onGround = p.onGround();
                }
            }
        } else {
            // The client is within the idle threshold of its last sent position; the error may carry into the next tick.
            uncertainty = 2.0D * idleThreshold(bestInput.model);
        }

        if (grace > 0) {
            grace--;
        } else if (!untrusted && !failed && p.hasPosition() && best.onGround) {
            hasSafePosition = true;
            safeX = state.x;
            safeY = state.y;
            safeZ = state.z;
        }
    }

    /** Starts a fresh track at the client's position, judging nothing for a few ticks. */
    private void resync(MovementPacket p, double vx, double vy, double vz) {
        synced = true;
        packetsSinceSync = 0;
        state.x = p.x();
        state.y = p.y();
        state.z = p.z();
        state.vx = vx;
        state.vy = vy;
        state.vz = vz;
        state.onGround = p.onGround();
        state.hasSupport = false;
        state.onGroundNoBlocks = false;
        state.fallDistance = 0.0D;
        state.noJumpDelay = 0;
        state.horizontalCollision = false;
        state.verticalCollision = false;
        state.stuckX = 0.0D;
        state.stuckY = 0.0D;
        state.stuckZ = 0.0D;
        lastReportedX = p.x();
        lastReportedY = p.y();
        lastReportedZ = p.z();
        grace = settings.graceTicks();
        uncertainty = 0.0D;
        velocities.clear();
    }

    /** Tracks the client without judging it, keeping a velocity estimate for when judging resumes. */
    private void follow(MovementPacket p) {
        if (p.hasPosition()) {
            double vx = p.x() - lastReportedX;
            double vy = p.y() - lastReportedY;
            double vz = p.z() - lastReportedZ;
            resync(p, vx * 0.91D, (vy - 0.08D) * 0.98D, vz * 0.91D);
        } else {
            grace = settings.graceTicks();
        }
        // Velocity applied while not judging is already in the client's movement.
        velocities.clear();
    }

    private static double idleThreshold(int model) {
        return (model & MovementInput.Model.LEGACY_IDLE) != 0 ? 0.03D : IDLE_MOVE;
    }

    private String unsupportedReason() {
        if (confirmedEnv.unsupported() != null) {
            return confirmedEnv.unsupported();
        }
        for (PendingEnvironment pending : pendingEnvs) {
            if (pending.environment().unsupported() != null) {
                return pending.environment().unsupported();
            }
        }
        return null;
    }

    /** Right after the server's item-use state changed, the client may still be in the other state. */
    private boolean usingItemUncertain(long tick) {
        return tick - usingChangedTick <= pingTicks + 3L;
    }

    private boolean nearUncertainBlock(long tick) {
        double margin = 2.5D;
        for (UncertainBlock block : uncertainBlocks) {
            if (block.untilTick() >= tick
                && block.x() >= state.x - margin && block.x() <= state.x + margin
                && block.y() >= state.y - margin - 1 && block.y() <= state.y + margin + 1
                && block.z() >= state.z - margin && block.z() <= state.z + margin) {
                return true;
            }
        }
        return false;
    }

    /** Switches the client-version model after it explains the movement better several times. */
    private void learnModel(int modelBefore, double metricBefore) {
        if (bestInput.model != model && bestMetric < settings.threshold() && metricBefore > settings.threshold()) {
            if (++modelVotes >= 3) {
                model = bestInput.model;
                modelVotes = 0;
            }
        }
    }

    /** Names the likely cheat for a failed prediction, by re-running the search without one restriction. */
    private String diagnose(MovementPacket p, List<Start> starts, long tick, boolean mayFly, boolean canGlide,
                            double dx, double dy, double dz) {
        if (!p.hasPosition()) {
            return "freeze";
        }
        double savedMetric = bestMetric;
        Start savedStart = bestStart;
        PlayerState savedBest = new PlayerState().copyFrom(best);
        MovementInput savedInput = new MovementInput().copyFrom(bestInput);
        String result = null;

        // An explanation counts when it removes most of the offset.
        double explained = Math.max(settings.threshold(), savedMetric * 0.5D);
        if (serverUsingItem) {
            bestMetric = Double.MAX_VALUE;
            claimedTemplate(tick, mayFly, canGlide);
            template.usingItem = false;
            search(p, starts);
            if (bestMetric <= explained) {
                result = "noslow";
            }
        }
        if (result == null && !mayFly) {
            // Flying without permission.
            bestMetric = Double.MAX_VALUE;
            claimedTemplate(tick, true, canGlide);
            template.flying = true;
            template.gliding = false;
            search(p, starts);
            if (bestMetric <= explained) {
                result = "fly";
            }
        }
        if (result == null) {
            // Sprinting without forward input (omni-sprint).
            bestMetric = Double.MAX_VALUE;
            for (int strafe = -1; strafe <= 1; strafe++) {
                for (int forward = -1; forward <= 0; forward++) {
                    forceSprintInput(p, starts.get(0), forward, strafe, tick, mayFly, canGlide);
                }
            }
            if (bestMetric <= explained) {
                result = "omnisprint";
            }
        }

        bestMetric = savedMetric;
        bestStart = savedStart;
        best.copyFrom(savedBest);
        bestInput.copyFrom(savedInput);

        if (result != null) {
            return result;
        }
        if (state.inWater || state.inLava) {
            if (dy > 0 && Math.abs(dy) > Math.hypot(dx, dz)) {
                return "jesus";
            }
            return horizontalOffset(p, dx, dz) > 0 ? "water-speed" : "water-slow";
        }
        if (savedInput.gliding) {
            return "elytra";
        }
        double horizontal = Math.hypot(dx, dz);
        if (Math.abs(dy) > horizontal) {
            if (dy > 0) {
                return savedBest.onGround || state.onGround ? "step" : "fly";
            }
            return "fastfall";
        }
        return horizontalOffset(p, dx, dz) > 0 ? "speed" : "slow";
    }

    private void forceSprintInput(MovementPacket p, Start start, int forward, int strafe, long tick,
                                  boolean mayFly, boolean canGlide) {
        claimedTemplate(tick, mayFly, canGlide);
        input.copyFrom(template);
        input.forward = forward;
        input.strafe = strafe;
        input.jump = lastJump;
        input.sprint = true;
        input.usingItem = false;
        sim.copyFrom(state);
        sim.vx = start.vx();
        sim.vy = start.vy();
        sim.vz = start.vz();
        physics.tick(sim, input, start.env(), region);
        double ddx = p.x() - sim.x;
        double ddy = p.y() - sim.y;
        double ddz = p.z() - sim.z;
        double metric = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
        if (metric < bestMetric) {
            bestMetric = metric;
        }
    }
}
