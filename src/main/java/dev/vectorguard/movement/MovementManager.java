package dev.vectorguard.movement;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.bukkit.BukkitPhysicsWorld;
import dev.vectorguard.movement.bukkit.EnvironmentSampler;
import dev.vectorguard.movement.physics.MovementInput;
import dev.vectorguard.movement.physics.PhysicsEnvironment;
import dev.vectorguard.packet.TransactionIds;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the movement trackers and connects them to the server: packets come in through the packet
 * bridge (already on the main thread, in arrival order), server state is sampled once per tick, and
 * results go out to the movement checks.
 */
public final class MovementManager implements org.bukkit.event.Listener {
    /** Oldest client the engine models; older clients (via ViaVersion) use different physics and are not judged. */
    private static final ClientVersion MIN_VERSION = ClientVersion.V_1_20;
    /** Last known position per player, readable from netty threads for block-change proximity. */
    private record Position(double x, double y, double z) {
    }

    private final VectorGuardPlugin plugin;
    private final Map<UUID, MovementTracker> trackers = new ConcurrentHashMap<>();
    private final Map<UUID, Position> positions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> ownSetbacks = new ConcurrentHashMap<>();
    private final Set<UUID> untracked = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastSetbackTick = new ConcurrentHashMap<>();
    /** Players whose move the server is applying right now, and whether that move is to be rejected. */
    private UUID applyingMove;
    private boolean rejectApplyingMove;
    private final Map<UUID, PredictionResult> lastResults = new ConcurrentHashMap<>();
    private long predictedPackets;
    private double averageMicros;
    private double averageSimulations;
    private final BukkitPhysicsWorld world = new BukkitPhysicsWorld();

    /** Real protocol versions reported by the proxy companion, when ViaVersion translates on the proxy. */
    private final Map<UUID, Integer> proxyProtocols = new ConcurrentHashMap<>();

    private boolean enabled = true;
    private boolean companion;
    private String secret = "";
    private boolean warnedNoSecret;
    private MovementTracker.Settings settings = MovementTracker.Settings.DEFAULT;

    public MovementManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        String root = "checks.movement.prediction.";
        enabled = plugin.getConfig().getBoolean("movement-engine.enabled", true);
        settings = new MovementTracker.Settings(
            plugin.getConfig().getDouble(root + "thresholds.offset-threshold", 1.0E-3D),
            plugin.getConfig().getInt("movement-engine.grace-ticks", 3),
            1.0E-6D);
        scaledSettings.clear();
        for (MovementTracker tracker : trackers.values()) {
            tracker.setSettings(settings);
        }
        companion = plugin.getConfig().getBoolean("proxy.companion", false);
        secret = plugin.getConfig().getString("proxy.secret", "");
        warnedNoSecret = false;
        if (companion && (secret == null || secret.isBlank())) {
            plugin.getLogger().warning("proxy.companion is on but proxy.secret is empty: no player's movement will be "
                + "judged until the secret from the proxy's " + dev.vectorguard.proxy.CompanionSecret.FILE + " is set.");
        }
    }

    /**
     * A version report from the proxy companion. Verified with the shared secret; a forged or stale one
     * is ignored, so a client cannot claim an old version to have its movement exempted.
     */
    public void onProxyMessage(Player player, byte[] data) {
        if (secret == null || secret.isBlank()) {
            if (!warnedNoSecret) {
                warnedNoSecret = true;
                plugin.getLogger().warning("Received a proxy companion message but proxy.secret is not set; ignoring it.");
            }
            return;
        }
        dev.vectorguard.proxy.ProxyMessage message = dev.vectorguard.proxy.ProxyMessage.decode(data, secret, System.currentTimeMillis());
        if (message == null || !message.player().equals(player.getUniqueId())) {
            plugin.getLogger().warning("Rejected an invalid proxy companion message for " + player.getName()
                + " (wrong secret, stale or forged).");
            return;
        }
        Integer previous = proxyProtocols.put(player.getUniqueId(), message.protocol());
        if (previous == null || previous != message.protocol()) {
            // Rebuild the tracker with the real version on the next packet.
            trackers.remove(player.getUniqueId());
            untracked.remove(player.getUniqueId());
        }
    }

    /** The client's real version: from the proxy companion when enabled, else from PacketEvents (and a backend ViaVersion). */
    public ClientVersion clientVersion(Player player) {
        if (companion) {
            Integer protocol = proxyProtocols.get(player.getUniqueId());
            return protocol == null ? null : ClientVersion.getById(protocol);
        }
        User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        return user == null ? null : user.getClientVersion();
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Null for players the engine does not judge (old clients, or the engine is off). */
    public MovementTracker tracker(Player player) {
        if (!enabled || plugin.getExemptionManager().bypassesBedrock(player)) {
            return null;
        }
        UUID uniqueId = player.getUniqueId();
        MovementTracker tracker = trackers.get(uniqueId);
        if (tracker != null || untracked.contains(uniqueId)) {
            return tracker;
        }
        ClientVersion version = clientVersion(player);
        if (version == null || version == ClientVersion.UNKNOWN) {
            // Not known yet (the proxy companion reports shortly after the player joins).
            return null;
        }
        if (version.isOlderThan(MIN_VERSION)) {
            untracked.add(uniqueId);
            return null;
        }
        tracker = new MovementTracker(initialModel(version));
        tracker.setSettings(settings);
        trackers.put(uniqueId, tracker);
        return tracker;
    }

    private static int initialModel(ClientVersion version) {
        int model = 0;
        if (version.isOlderThan(ClientVersion.V_1_20_5)) {
            model |= MovementInput.Model.LEGACY_EDGE | MovementInput.Model.LEGACY_JUMP;
        }
        if (version.isOlderThan(ClientVersion.V_1_21)) {
            model |= MovementInput.Model.LEGACY_STEP;
        }
        if (version.isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
            model |= MovementInput.Model.TRIG_DOUBLE;
        }
        if (version.isNewerThanOrEquals(ClientVersion.V_1_21_5)) {
            model |= MovementInput.Model.HORIZONTAL_ZEROING;
        }
        return model;
    }

    private MovementTracker tracker(UUID uniqueId) {
        Player player = Bukkit.getPlayer(uniqueId);
        return player == null ? null : tracker(player);
    }

    // ------------------------------------------------------------------ per tick

    /**
     * Before the packet queue drains: sample what the server knows and send a transaction behind
     * every change, so the trackers know when the client has it.
     */
    public void preTick(long tick) {
        if (!enabled) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            MovementTracker tracker = tracker(player);
            if (tracker == null) {
                continue;
            }
            boolean gliding = player.isGliding();
            tracker.sampleServer(player.isHandRaised(), player.getPing(), tick, player.isFlying(), gliding,
                gliding ? attachedRockets(player) : 0);
            PhysicsEnvironment environment = EnvironmentSampler.sample(player);
            if (!environment.equals(tracker.latestEnvironment())) {
                int transactionId = TransactionIds.next();
                tracker.pushEnvironment(environment, transactionId);
                User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
                if (user != null) {
                    plugin.getPacketEventsBridge().sendTransaction(player.getUniqueId(), user, transactionId);
                }
            }
        }
    }

    // ------------------------------------------------------------------ packets (main thread)

    public void onMovementPacket(Player player, PlayerData data, MovementPacket packet, long tick) {
        if (packet.hasPosition()) {
            positions.put(player.getUniqueId(), new Position(packet.x(), packet.y(), packet.z()));
        }
        MovementTracker tracker = tracker(player);
        if (tracker == null) {
            return;
        }

        world.bind(player.getWorld());
        tracker.setSettings(settingsFor(player));
        PredictionResult result = tracker.onMovement(packet, world, (x, y, z) -> hasCollidableEntitiesNear(player), tick);
        lastResults.put(player.getUniqueId(), result);
        if (result.simulations() > 0) {
            predictedPackets++;
            averageMicros += (result.nanos() / 1000.0D - averageMicros) * 0.01D;
            averageSimulations += (result.simulations() - averageSimulations) * 0.01D;
        }
        if (tracker.hasSafePosition()) {
            Location current = player.getLocation();
            data.setSetbackLocation(new Location(player.getWorld(), tracker.safeX(), tracker.safeY(), tracker.safeZ(),
                current.getYaw(), current.getPitch()));
        }
        plugin.getCheckManager().handleMovement(player, data, result, tick);
    }

    private final Map<String, MovementTracker.Settings> scaledSettings = new ConcurrentHashMap<>();

    /** The engine settings with the player's strictness profile applied to the offset threshold. */
    private MovementTracker.Settings settingsFor(Player player) {
        dev.vectorguard.punish.Strictness.Profile profile = plugin.getStrictness().profile(player);
        if (profile.movementMultiplier() == 1.0D) {
            return settings;
        }
        return scaledSettings.computeIfAbsent(profile.name(), name -> new MovementTracker.Settings(
            settings.threshold() * profile.movementMultiplier(), settings.graceTicks(), settings.exactMatch()));
    }

    /** Firework rockets currently boosting this gliding player. */
    private static int attachedRockets(Player player) {
        int count = 0;
        for (Entity entity : player.getNearbyEntities(3.0D, 3.0D, 3.0D)) {
            if (entity instanceof Firework firework && player.equals(firework.getAttachedTo())) {
                count++;
            }
        }
        return count;
    }

    /** Only asked for a failing prediction, so there is no entity query per packet. */
    private static boolean hasCollidableEntitiesNear(Player player) {
        for (Entity entity : player.getNearbyEntities(1.5D, 2.5D, 1.5D)) {
            if (entity instanceof Boat || entity instanceof Shulker || entity instanceof Minecart
                || entity instanceof LivingEntity living && living.isCollidable()) {
                return true;
            }
        }
        return false;
    }

    public void onEntityAction(UUID uniqueId, String action, long tick) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker == null) {
            return;
        }
        switch (action) {
            case "START_SPRINTING" -> tracker.onSprint(true);
            case "STOP_SPRINTING" -> tracker.onSprint(false);
            case "START_SNEAKING" -> tracker.onSneak(true);
            case "STOP_SNEAKING" -> tracker.onSneak(false);
            case "START_FLYING_WITH_ELYTRA" -> tracker.onStartGliding(tick);
            default -> {
            }
        }
    }

    /** Client abilities packet: creative flight toggled by double-jumping. */
    public void onAbilities(UUID uniqueId, boolean flying) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onFlying(flying);
        }
    }

    public void onInput(UUID uniqueId, boolean forward, boolean backward, boolean left, boolean right,
                        boolean jump, boolean shift) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onInput(forward, backward, left, right, jump, shift);
        }
    }

    public void onAttack(UUID uniqueId) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onAttack();
        }
    }

    public void onVelocity(UUID uniqueId, double x, double y, double z, int transactionId) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onVelocity(x, y, z, transactionId);
        }
    }

    public void onExplosion(UUID uniqueId, double x, double y, double z, int transactionId) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onExplosion(x, y, z, transactionId);
        }
    }

    public void onTeleport(UUID uniqueId, int teleportId, double x, double y, double z,
                           boolean relX, boolean relY, boolean relZ, double vx, double vy, double vz) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onTeleport(teleportId, x, y, z, relX, relY, relZ, vx, vy, vz);
        }
    }

    public void onTeleportConfirm(UUID uniqueId, int teleportId) {
        MovementTracker tracker = tracker(uniqueId);
        if (tracker != null) {
            tracker.onTeleportConfirm(teleportId);
        }
    }

    public void onPong(UUID uniqueId, int transactionId) {
        MovementTracker tracker = trackers.get(uniqueId);
        if (tracker != null) {
            tracker.onPong(transactionId);
        }
    }

    /** A block the player placed or broke, or the server changed near them: the client may see it differently for a while. */
    public void onBlockUncertain(UUID uniqueId, int x, int y, int z, long tick) {
        MovementTracker tracker = trackers.get(uniqueId);
        Player player = Bukkit.getPlayer(uniqueId);
        if (tracker != null && player != null) {
            int pingTicks = (player.getPing() + 49) / 50;
            tracker.markUncertainBlock(x, y, z, tick + pingTicks * 2L + 6L);
        }
    }

    /** The last position the client reported, or null. */
    public double[] lastPosition(UUID uniqueId) {
        Position position = positions.get(uniqueId);
        return position == null ? null : new double[] {position.x(), position.y(), position.z()};
    }

    /** Netty-thread safe: whether a block change at this position is close enough to the player to matter. */
    public boolean isNear(UUID uniqueId, double x, double y, double z) {
        Position position = positions.get(uniqueId);
        if (position == null) {
            return false;
        }
        double dx = x + 0.5D - position.x();
        double dy = y + 0.5D - position.y();
        double dz = z + 0.5D - position.z();
        return dx * dx + dy * dy + dz * dz < 36.0D;
    }

    // ------------------------------------------------------------------ setbacks and lifecycle

    /** Teleports the player back to its last verified ground position. */
    /**
     * The server is applying a movement packet (PlayerMoveEvent fires inside its handling). Judge the
     * queued packets now, so a failed move is rejected before the server accepts it: cancelling the event
     * makes Paper put the player back where it was, and the illegal position is never stored or sent to
     * other players. This is the same idea as Grim's packet-level setbacks, done inside Paper's own
     * movement handling.
     */
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onServerMove(org.bukkit.event.player.PlayerMoveEvent event) {
        if (!enabled || applyingMove != null) {
            return;
        }
        Player player = event.getPlayer();
        if (tracker(player) == null) {
            return;
        }
        applyingMove = player.getUniqueId();
        rejectApplyingMove = false;
        try {
            plugin.getPacketEventsBridge().flushMainThreadQueue();
        } finally {
            applyingMove = null;
        }
        if (rejectApplyingMove) {
            rejectApplyingMove = false;
            event.setCancelled(true);
            MovementTracker tracker = tracker(player);
            if (tracker != null) {
                // Paper sends the player back with an absolute, zero-velocity teleport.
                tracker.expectOwnSetback();
            }
        }
    }

    public boolean setback(Player player, Location fallback) {
        // Inside the server's handling of this player's move: reject the move instead of teleporting.
        if (player.getUniqueId().equals(applyingMove)) {
            rejectApplyingMove = true;
            return true;
        }
        // One setback per player per tick: the instant setback and the VL ladder may both ask for one.
        Long last = lastSetbackTick.put(player.getUniqueId(), plugin.getCurrentTick());
        if (last != null && last == plugin.getCurrentTick()) {
            return true;
        }
        MovementTracker tracker = tracker(player);
        Location target = fallback;
        if (tracker != null && tracker.hasSafePosition()) {
            Location current = player.getLocation();
            target = new Location(player.getWorld(), tracker.safeX(), tracker.safeY(), tracker.safeZ(),
                current.getYaw(), current.getPitch());
        }
        if (target == null || target.getWorld() == null || !target.getWorld().equals(player.getWorld())) {
            return false;
        }
        ownSetbacks.put(player.getUniqueId(), System.currentTimeMillis());
        player.setVelocity(new Vector());
        boolean teleported = player.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
        // After the teleport event (which resets the tracker): the next confirmed teleport is this one.
        if (teleported && tracker != null) {
            tracker.expectOwnSetback();
        }
        return teleported;
    }

    /** True right after our own setback, so the teleport exemption is not granted for it. */
    public boolean isOwnSetback(Player player) {
        Long at = ownSetbacks.remove(player.getUniqueId());
        return at != null && System.currentTimeMillis() - at < 1000L;
    }

    public void reset(Player player) {
        MovementTracker tracker = trackers.get(player.getUniqueId());
        if (tracker != null) {
            tracker.reset();
        }
    }

    public void resetAll() {
        for (MovementTracker tracker : trackers.values()) {
            tracker.reset();
        }
    }

    public void remove(UUID uniqueId) {
        trackers.remove(uniqueId);
        untracked.remove(uniqueId);
        lastResults.remove(uniqueId);
        proxyProtocols.remove(uniqueId);
        lastSetbackTick.remove(uniqueId);
        positions.remove(uniqueId);
        ownSetbacks.remove(uniqueId);
    }

    public int trackedCount() {
        return trackers.size();
    }

    /** Running average cost of predicting one packet, in microseconds. */
    public double averageMicros() {
        return averageMicros;
    }

    public double averageSimulations() {
        return averageSimulations;
    }

    public long predictedPackets() {
        return predictedPackets;
    }

    /** Short status for staff views: whether and how the engine is judging this player right now. */
    public String status(Player player) {
        if (!enabled) {
            return "engine disabled";
        }
        if (untracked.contains(player.getUniqueId())) {
            return "not judged (client older than 1.20)";
        }
        if (companion && !proxyProtocols.containsKey(player.getUniqueId())) {
            return "waiting for the proxy to report the client version";
        }
        PredictionResult last = lastResults.get(player.getUniqueId());
        if (last == null) {
            return "waiting for movement";
        }
        if (last.skipReason() != null) {
            return "paused: " + last.skipReason();
        }
        return last.failed() ? "FAILING (" + (last.diagnosis() == null ? "unknown" : last.diagnosis()) + ")" : "verified";
    }
}
