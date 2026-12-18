package dev.vectorguard.prevention;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.world.FastBreakCheck;
import dev.vectorguard.check.world.PlaceGeometry;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.movement.MovementTracker;
import dev.vectorguard.violation.ViolationState;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stops cheated actions instead of only punishing them. Runs inside the server's own handling of each
 * action (damage, placement, breaking, inventory clicks, bow shots), at HIGH priority so the action can
 * be cancelled before it takes effect.
 *
 * Two kinds of prevention:
 * - Per action: things that are impossible right now (a hit beyond reach, through a wall, behind the
 *   player or on a second entity in the same client tick; a critical without a fall; a block broken
 *   too early; a placement that is too far, against a hidden face or against air).
 * - Mitigation: while a player has recently been flagged by a check whose cheat cannot be judged on
 *   one action (aimbot, killaura patterns, autoclicker, scaffold...), that kind of action is blocked.
 *
 * Movement is prevented separately by setbacks.
 */
public final class PreventionManager implements Listener {
    private static final Attribute ENTITY_RANGE = attribute("entity_interaction_range");
    private static final Attribute BLOCK_RANGE = attribute("block_interaction_range");

    /** A placement kept briefly so a failed rotation check can undo it. */
    private record Placed(int x, int y, int z, BlockState replaced, Material type, long tick) {
    }

    private final VectorGuardPlugin plugin;
    private final Map<UUID, Set<Integer>> multiTargetHits = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Placed>> placements = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> prevented = new ConcurrentHashMap<>();

    private boolean enabled = true;
    private double combatPreventVl = 1.0D;
    private long combatWindowMs = 3000L;
    private List<String> combatChecks = List.of();
    private boolean reachEnabled = true;
    private double reachLeniency = 0.3D;
    private boolean wallsEnabled = true;
    private boolean angleEnabled = true;
    private double maxAttackAngle = 90.0D;
    private boolean multiTargetEnabled = true;
    private boolean criticalsEnabled = true;
    private boolean maceEnabled = true;
    private double damageMultiplier = 0.0D;

    private boolean breakEnabled = true;
    private boolean placeEnabled = true;
    private boolean undoPlacements = true;
    private double placePreventVl = 1.0D;
    private long placeWindowMs = 3000L;

    private double inventoryPreventVl = 1.0D;
    private long inventoryWindowMs = 3000L;
    private List<String> inventoryChecks = List.of();
    private double bowPreventVl = 1.0D;
    private double crystalPreventVl = 1.0D;

    public PreventionManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("prevention");
        if (root == null) {
            root = plugin.getConfig().createSection("prevention");
        }
        enabled = root.getBoolean("enabled", true);
        combatPreventVl = root.getDouble("combat.prevent-vl", 1.0D);
        combatWindowMs = root.getLong("combat.window-ms", 3000L);
        combatChecks = root.getStringList("combat.checks");
        if (combatChecks.isEmpty()) {
            combatChecks = List.of("killaura", "aimbot-v1", "triggerbot", "autoclicker", "reach", "hitbox-expand",
                "criticals", "mace-spoof", "mace-swap", "auto-weapon");
        }
        damageMultiplier = Math.max(0.0D, Math.min(1.0D, root.getDouble("combat.damage-multiplier", 0.0D)));
        reachEnabled = root.getBoolean("combat.reach", true);
        reachLeniency = root.getDouble("combat.reach-leniency", 0.3D);
        wallsEnabled = root.getBoolean("combat.through-walls", true);
        angleEnabled = root.getBoolean("combat.out-of-view", true);
        maxAttackAngle = root.getDouble("combat.max-attack-angle", 90.0D);
        multiTargetEnabled = root.getBoolean("combat.multi-target", true);
        criticalsEnabled = root.getBoolean("combat.fake-criticals", true);
        maceEnabled = root.getBoolean("combat.fake-mace-falls", true);

        breakEnabled = root.getBoolean("world.fast-break", true);
        placeEnabled = root.getBoolean("world.invalid-placements", true);
        undoPlacements = root.getBoolean("world.undo-unseen-placements", true);
        placePreventVl = root.getDouble("world.prevent-vl", 1.0D);
        placeWindowMs = root.getLong("world.window-ms", 3000L);

        inventoryPreventVl = root.getDouble("inventory.prevent-vl", 1.0D);
        inventoryWindowMs = root.getLong("inventory.window-ms", 3000L);
        inventoryChecks = root.getStringList("inventory.checks");
        if (inventoryChecks.isEmpty()) {
            inventoryChecks = List.of("inventory-cleaner", "auto-armor", "autototem");
        }
        bowPreventVl = root.getDouble("bow.prevent-vl", 1.0D);
        crystalPreventVl = root.getDouble("crystals.prevent-vl", 1.0D);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** How many actions of each kind were stopped since startup, for the GUI. */
    public Map<String, AtomicLong> preventedCounts() {
        return prevented;
    }

    // ------------------------------------------------------------------ multi-target (netty thread)

    private final Map<UUID, long[]> lastAttack = new ConcurrentHashMap<>();

    /** Netty thread, in packet order: a movement packet ends the client's tick. */
    public void onClientMovement(UUID player) {
        long[] last = lastAttack.get(player);
        if (last != null) {
            last[2] = 1L;
        }
    }

    /**
     * Netty thread, in packet order: an attack. A second entity attacked in the same client tick (no
     * movement packet in between, arriving together) cannot come from one crosshair.
     */
    public void onAttackPacket(UUID player, int entityId, long receivedMillis) {
        long[] last = lastAttack.computeIfAbsent(player, id -> new long[] {-1L, 0L, 1L});
        boolean sameTick = last[2] == 0L && receivedMillis - last[1] < 25L;
        if (sameTick && last[0] != entityId) {
            Set<Integer> hits = multiTargetHits.computeIfAbsent(player, id -> ConcurrentHashMap.newKeySet());
            if (hits.size() < 64) {
                hits.add(entityId);
            }
        }
        last[0] = entityId;
        last[1] = receivedMillis;
        last[2] = 0L;
    }

    /** Whether a hit on this entity was marked as a second target of one client tick (for tests). */
    boolean isMarked(UUID player, int entityId) {
        Set<Integer> hits = multiTargetHits.get(player);
        return hits != null && hits.contains(entityId);
    }

    // ------------------------------------------------------------------ combat

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!enabled || !(event.getDamager() instanceof Player attacker)
            || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            return;
        }
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR
            || isBypassed(attacker)) {
            return;
        }
        Entity victim = event.getEntity();
        PlayerData data = plugin.getPlayerDataManager().getOrCreate(attacker);

        if (victim instanceof EnderCrystal) {
            if (recentlyFlagged(attacker, List.of("crystal-aura"), crystalPreventVl, combatWindowMs)) {
                stop(event, attacker, "crystal", "crystal-aura flagged");
            }
            return;
        }

        Set<Integer> multi = multiTargetHits.get(attacker.getUniqueId());
        if (multiTargetEnabled && multi != null && multi.remove(victim.getEntityId())) {
            stop(event, attacker, "multi-target", "second entity hit in one client tick");
            return;
        }

        String flagged = flaggedCheck(attacker, combatChecks, combatPreventVl, combatWindowMs);
        if (flagged != null) {
            if (damageMultiplier <= 0.0D) {
                stop(event, attacker, "hit", flagged + " flagged recently");
            } else {
                event.setDamage(event.getDamage() * damageMultiplier);
                count("hit-reduced");
            }
            return;
        }

        Location eye = attacker.getEyeLocation();
        List<BoundingBox> boxes = compensatedBoxes(attacker, victim);

        if (reachEnabled) {
            double range = value(attacker, ENTITY_RANGE, 3.0D);
            double distance = Double.MAX_VALUE;
            for (BoundingBox box : boxes) {
                distance = Math.min(distance, distanceTo(eye, box));
            }
            if (distance > range + reachLeniency) {
                stop(event, attacker, "reach", String.format(Locale.ROOT, "distance=%.2f range=%.2f", distance, range));
                return;
            }
        }

        if (angleEnabled) {
            double angle = Double.MAX_VALUE;
            Vector look = eye.getDirection();
            for (BoundingBox box : boxes) {
                Vector toBox = closestPoint(eye, box).subtract(eye.toVector());
                if (toBox.lengthSquared() < 1.0E-6D) {
                    angle = 0.0D;
                    break;
                }
                angle = Math.min(angle, Math.toDegrees(look.angle(toBox)));
            }
            if (angle > maxAttackAngle) {
                stop(event, attacker, "out-of-view", String.format(Locale.ROOT, "angle=%.0f", angle));
                return;
            }
        }

        if (wallsEnabled && hitThroughWall(attacker, eye, boxes)) {
            stop(event, attacker, "through-wall", "no line of sight");
            return;
        }

        // The attack is handled before the movement packets ahead of it are predicted; only trust the
        // engine when it has caught up with the position the server has.
        MovementTracker tracker = plugin.getMovementManager().tracker(attacker);
        Location at = attacker.getLocation();
        boolean verified = tracker != null && tracker.isJudging()
            && Math.abs(at.getX() - tracker.x()) < 1.0E-6D && Math.abs(at.getY() - tracker.y()) < 1.0E-6D
            && Math.abs(at.getZ() - tracker.z()) < 1.0E-6D;
        if (criticalsEnabled && verified && event.isCritical() && !tracker.couldCrit()) {
            // A critical needs a real fall; the engine knows the player is not falling.
            event.setDamage(event.getDamage() / 1.5D);
            count("fake-critical");
            debug(attacker, "fake-critical", "critical without falling, damage reduced");
        }

        if (maceEnabled && verified && isMace(attacker.getInventory().getItemInMainHand())
            && attacker.getFallDistance() > tracker.fallDistance() + 1.5D) {
            stop(event, attacker, "mace", String.format(Locale.ROOT, "claimed fall=%.1f verified=%.1f",
                attacker.getFallDistance(), tracker.fallDistance()));
        }
    }

    /** The victim's boxes over the time the attacker's screen may lag behind: ping plus 3 ticks of interpolation. */
    private List<BoundingBox> compensatedBoxes(Player attacker, Entity victim) {
        BoundingBox current = victim.getBoundingBox().expand(0.1D);
        if (!(victim instanceof Player target)) {
            // Mobs: allow for their movement during the attacker's ping.
            double grow = 0.1D + Math.min(1.5D, victim.getVelocity().length() * (attacker.getPing() / 50.0D + 3.0D));
            return List.of(victim.getBoundingBox().expand(grow));
        }
        PlayerData targetData = plugin.getPlayerDataManager().get(target.getUniqueId());
        if (targetData == null) {
            return List.of(current);
        }
        long ticks = attacker.getPing() / 50L + 4L;
        long now = plugin.getCurrentTick();
        double halfWidth = current.getWidthX() / 2.0D;
        double height = current.getHeight();
        List<BoundingBox> boxes = new java.util.ArrayList<>();
        boxes.add(current);
        for (PositionSnapshot snapshot : targetData.getPositionHistory()) {
            if (now - snapshot.tick() <= ticks) {
                boxes.add(new BoundingBox(snapshot.x() - halfWidth, snapshot.y() - 0.1D, snapshot.z() - halfWidth,
                    snapshot.x() + halfWidth, snapshot.y() + height, snapshot.z() + halfWidth));
            }
        }
        return boxes;
    }

    /** Blocked only when every compensated position is behind a solid block. */
    private static boolean hitThroughWall(Player attacker, Location eye, List<BoundingBox> boxes) {
        for (BoundingBox box : boxes) {
            for (Vector target : new Vector[] {closestPoint(eye, box), box.getCenter()}) {
                Vector direction = target.clone().subtract(eye.toVector());
                double length = direction.length();
                if (length < 1.0E-3D) {
                    return false;
                }
                RayTraceResult hit = attacker.getWorld().rayTraceBlocks(eye, direction.normalize(), length,
                    FluidCollisionMode.NEVER, true);
                if (hit == null || hit.getHitBlock() == null || !hit.getHitBlock().getType().isOccluding()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static Vector closestPoint(Location eye, BoundingBox box) {
        return new Vector(
            Math.max(box.getMinX(), Math.min(eye.getX(), box.getMaxX())),
            Math.max(box.getMinY(), Math.min(eye.getY(), box.getMaxY())),
            Math.max(box.getMinZ(), Math.min(eye.getZ(), box.getMaxZ())));
    }

    private static double distanceTo(Location eye, BoundingBox box) {
        return closestPoint(eye, box).distance(eye.toVector());
    }

    private static boolean isMace(ItemStack item) {
        return item != null && item.getType().name().equals("MACE");
    }

    // ------------------------------------------------------------------ world

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStartBreaking(BlockDamageEvent event) {
        FastBreakCheck check = fastBreak();
        if (check != null) {
            check.start(event.getPlayer(), event.getBlock(), event.getInstaBreak());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAbortBreaking(BlockDamageAbortEvent event) {
        FastBreakCheck check = fastBreak();
        if (check != null) {
            check.abort(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        FastBreakCheck check = fastBreak();
        if (check == null) {
            return;
        }
        String verdict = check.judgeBreak(event.getPlayer(), event.getBlock());
        if (verdict != null && enabled && breakEnabled && !isBypassed(event.getPlayer())) {
            event.setCancelled(true);
            count("fast-break");
            debug(event.getPlayer(), "fast-break", verdict);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (!enabled || !placeEnabled || player.getGameMode() == GameMode.SPECTATOR || isBypassed(player)) {
            return;
        }
        if (recentlyFlagged(player, List.of("place"), placePreventVl, placeWindowMs)) {
            stop(event, player, "place", "place flagged recently");
            return;
        }
        Block against = event.getBlockAgainst();
        Block placed = event.getBlockPlaced();
        MovementTracker tracker = plugin.getMovementManager().tracker(player);
        boolean teleporting = tracker != null && tracker.isTeleporting();
        if (!teleporting) {
            if (against.getType().isAir() && !against.equals(placed)) {
                stop(event, player, "air-place", "clicked air");
                return;
            }
            Location eye = player.getEyeLocation();
            double range = value(player, BLOCK_RANGE, player.getGameMode() == GameMode.CREATIVE ? 5.0D : 4.5D);
            double distance = PlaceGeometry.distanceToBlock(eye.getX(), eye.getY(), eye.getZ(),
                against.getX(), against.getY(), against.getZ());
            if (distance > range + 0.5D) {
                stop(event, player, "far-place", String.format(Locale.ROOT, "distance=%.2f", distance));
                return;
            }
            BlockFace face = against.equals(placed) ? null : against.getFace(placed);
            if (face != null) {
                double crouchEye = eye.getY() - 0.35D;
                boolean visible = PlaceGeometry.faceVisible(face.getModX(), face.getModY(), face.getModZ(),
                    eye.getX(), eye.getY(), eye.getZ(), against.getX(), against.getY(), against.getZ(), 0.1D)
                    || PlaceGeometry.faceVisible(face.getModX(), face.getModY(), face.getModZ(),
                    eye.getX(), crouchEye, eye.getZ(), against.getX(), against.getY(), against.getZ(), 0.1D);
                if (!visible) {
                    stop(event, player, "hidden-face", "face " + face + " points away");
                    return;
                }
            }
        }
        if (undoPlacements) {
            Deque<Placed> recent = placements.computeIfAbsent(player.getUniqueId(), id -> new ArrayDeque<>());
            recent.addFirst(new Placed(placed.getX(), placed.getY(), placed.getZ(), event.getBlockReplacedState(),
                placed.getType(), plugin.getCurrentTick()));
            while (recent.size() > 8) {
                recent.removeLast();
            }
        }
    }

    /**
     * The Place check found that a placement was made without looking at the block: put back what was
     * there and return the item. Called on the main thread from the check.
     */
    public void undoPlacement(Player player, int clickedX, int clickedY, int clickedZ, int faceX, int faceY, int faceZ) {
        if (!enabled || !placeEnabled || !undoPlacements || isBypassed(player)) {
            return;
        }
        Deque<Placed> recent = placements.get(player.getUniqueId());
        if (recent == null) {
            return;
        }
        long now = plugin.getCurrentTick();
        for (java.util.Iterator<Placed> it = recent.iterator(); it.hasNext(); ) {
            Placed placed = it.next();
            boolean matches = now - placed.tick() <= 10L
                && (placed.x() == clickedX + faceX && placed.y() == clickedY + faceY && placed.z() == clickedZ + faceZ
                || placed.x() == clickedX && placed.y() == clickedY && placed.z() == clickedZ);
            if (!matches) {
                continue;
            }
            it.remove();
            Block block = player.getWorld().getBlockAt(placed.x(), placed.y(), placed.z());
            if (block.getType() != placed.type()) {
                return;
            }
            placed.replaced().update(true, false);
            if (player.getGameMode() != GameMode.CREATIVE) {
                Map<Integer, ItemStack> left = player.getInventory().addItem(new ItemStack(placed.type()));
                left.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
            }
            count("unseen-place");
            debug(player, "unseen-place", "placement undone at " + placed.x() + "," + placed.y() + "," + placed.z());
            return;
        }
    }

    // ------------------------------------------------------------------ inventory and bows

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (enabled && event.getWhoClicked() instanceof Player player && !isBypassed(player)
            && recentlyFlagged(player, inventoryChecks, inventoryPreventVl, inventoryWindowMs)) {
            event.setCancelled(true);
            count("inventory");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (enabled && !isBypassed(player) && recentlyFlagged(player, List.of("autototem"), inventoryPreventVl, inventoryWindowMs)) {
            event.setCancelled(true);
            count("inventory");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (enabled && event.getEntity() instanceof Player player && !isBypassed(player)
            && recentlyFlagged(player, List.of("bow-manipulation"), bowPreventVl, combatWindowMs)) {
            event.setCancelled(true);
            count("bow");
            debug(player, "bow", "bow-manipulation flagged recently");
        }
    }

    // ------------------------------------------------------------------ helpers

    private boolean recentlyFlagged(Player player, List<String> checks, double minVl, long windowMs) {
        return flaggedCheck(player, checks, minVl, windowMs) != null;
    }

    /** The first listed check that flagged the player within the window while at or above the VL. */
    private String flaggedCheck(Player player, List<String> checks, double minVl, long windowMs) {
        long now = System.currentTimeMillis();
        for (String id : checks) {
            ViolationState state = plugin.getViolationManager().getState(player.getUniqueId(), id);
            if (state != null && state.getViolationLevel() >= minVl && now - state.getLastFlagMillis() <= windowMs) {
                return id;
            }
        }
        return null;
    }

    private boolean isBypassed(Player player) {
        // Not paused on low TPS: per-hit and placement validation do not depend on server tick timing (the
        // reach compensation only gets more lenient when ticks are long), and FastBreak pauses itself.
        return plugin.getExemptionManager().bypassesBedrock(player)
            || player.hasPermission("vectorguard.bypass")
            || plugin.getExemptionManager().activeManual().containsKey(player.getUniqueId());
    }

    private void stop(org.bukkit.event.Cancellable event, Player player, String kind, String reason) {
        event.setCancelled(true);
        count(kind);
        debug(player, kind, reason);
    }

    private void count(String kind) {
        prevented.computeIfAbsent(kind, k -> new AtomicLong()).incrementAndGet();
    }

    private void debug(Player player, String kind, String reason) {
        plugin.getDebugManager().publishDebug(player, "Prevented", kind + " (" + reason + ")");
    }

    private FastBreakCheck fastBreak() {
        for (Check check : plugin.getCheckManager().getChecks()) {
            if (check instanceof FastBreakCheck fastBreak) {
                return fastBreak;
            }
        }
        return null;
    }

    private static double value(Player player, Attribute attribute, double fallback) {
        if (attribute == null) {
            return fallback;
        }
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }

    private static Attribute attribute(String key) {
        for (String candidate : new String[] {key, "player." + key, "generic." + key}) {
            try {
                Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(candidate));
                if (attribute != null) {
                    return attribute;
                }
            } catch (Throwable ignored) {
                // Older registries throw for unknown keys.
            }
        }
        return null;
    }

    public void forget(UUID uniqueId) {
        multiTargetHits.remove(uniqueId);
        placements.remove(uniqueId);
        lastAttack.remove(uniqueId);
    }
}
