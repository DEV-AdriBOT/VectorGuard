package dev.vectorguard.check.world;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.MovementPacket;
import dev.vectorguard.movement.MovementTracker;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Block placements a vanilla client cannot make; together they catch scaffold, tower, air-place and
 * reach-place cheats.
 *
 * - far: the clicked block is beyond the player's block interaction range.
 * - face: the clicked face points away from the player's eye (placing against a hidden face).
 * - rotation: the player was not looking at the clicked block (silent-rotation scaffolds).
 * - air: the clicked block is air (air-place).
 * - cursor: the cursor position lies outside the block (fabricated packet).
 * - rate: more placements in one client tick than clicking allows.
 *
 * The crosshair target is picked at the start of the client's tick, with the rotation that tick then
 * sends in its movement packet, so a placement is judged when the next movement packet arrives, from
 * the position before it and the rotation in it.
 */
public final class PlaceCheck extends Check {
    private static final Attribute BLOCK_INTERACTION_RANGE = attribute("block_interaction_range");

    private record Pending(BlockPlacement placement, double eyeX, double eyeY, double eyeZ, double eyeCrouchY,
                           boolean airClicked, double range) {
    }

    private static final class State {
        final List<Pending> pending = new ArrayList<>(2);
        float yaw;
        float pitch;
        int placementsThisTick;
        long lastMovementMillis;
    }

    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    private double faceEpsilon = 0.03D;
    private double reachLeniency = 0.1D;
    private double rayGrow = 0.05D;
    private int maxPlacementsPerTick = 3;

    public PlaceCheck(VectorGuardPlugin plugin) {
        super(plugin, "place", "Place", CheckCategory.WORLD);
    }

    @Override
    public boolean pausesOnLowTps() {
        return false;
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        faceEpsilon = thresholds.getDouble("face-epsilon", 0.03D);
        reachLeniency = thresholds.getDouble("reach-leniency", 0.1D);
        rayGrow = thresholds.getDouble("ray-leniency", 0.05D);
        maxPlacementsPerTick = thresholds.getInt("max-placements-per-tick", 3);
    }

    @Override
    public void onBlockPlacementPacket(Player player, PlayerData data, BlockPlacement placement, long tick) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        State state = states.computeIfAbsent(player.getUniqueId(), id -> new State());

        if (!PlaceGeometry.cursorValid(placement.cursorX(), placement.cursorY(), placement.cursorZ())) {
            fail(player, data, 2.0D, String.format(Locale.ROOT, "type=cursor cursor=%.3f,%.3f,%.3f",
                placement.cursorX(), placement.cursorY(), placement.cursorZ()));
            return;
        }

        // Idle clients send no movement packets, so only count within a tick the client is visibly sending.
        long now = System.currentTimeMillis();
        if (now - state.lastMovementMillis > 60L) {
            state.placementsThisTick = 0;
            state.lastMovementMillis = now;
        }
        if (++state.placementsThisTick > maxPlacementsPerTick) {
            fail(player, data, 1.0D, "type=rate placements=" + state.placementsThisTick + " in one tick");
        }

        double[] position = plugin.getMovementManager().lastPosition(player.getUniqueId());
        MovementTracker teleportCheck = plugin.getMovementManager().tracker(player);
        if (position == null || teleportCheck != null && teleportCheck.isTeleporting()) {
            // Around a teleport or setback the last known position is not where the client clicked from.
            return;
        }
        double scale = scale(player);
        Block clicked = player.getWorld().getBlockAt(placement.x(), placement.y(), placement.z());
        MovementTracker tracker = plugin.getMovementManager().tracker(player);
        boolean uncertain = tracker != null && tracker.isUncertainBlock(placement.x(), placement.y(), placement.z(), tick);
        boolean air = clicked.getType().isAir() && !uncertain;
        double range = value(player, BLOCK_INTERACTION_RANGE, player.getGameMode() == GameMode.CREATIVE ? 5.0D : 4.5D);
        boolean lying = tracker != null && tracker.lying();
        double standing = lying ? 0.4D * scale : 1.62D * scale;
        double crouching = lying ? 0.4D * scale : 1.27D * scale;
        state.pending.add(new Pending(placement, position[0], position[1] + standing, position[2], position[1] + crouching, air, range));
        if (state.pending.size() > 8) {
            state.pending.remove(0);
        }
    }

    @Override
    public void onMovementPacket(Player player, PlayerData data, MovementPacket packet, long tick) {
        State state = states.computeIfAbsent(player.getUniqueId(), id -> new State());
        if (packet.hasRotation()) {
            state.yaw = packet.yaw();
            state.pitch = packet.pitch();
        }
        state.placementsThisTick = 0;
        state.lastMovementMillis = packet.receivedMillis();
        if (state.pending.isEmpty()) {
            return;
        }
        for (Pending pending : state.pending) {
            judge(player, data, state, pending);
        }
        state.pending.clear();
    }

    private void judge(Player player, PlayerData data, State state, Pending p) {
        BlockPlacement b = p.placement();
        if (p.airClicked()) {
            fail(player, data, 1.5D, String.format(Locale.ROOT, "type=air block=%d,%d,%d", b.x(), b.y(), b.z()));
            return;
        }

        // Either eye height: the sneaking pose follows the key a tick late.
        double distance = Math.min(
            PlaceGeometry.distanceToBlock(p.eyeX(), p.eyeY(), p.eyeZ(), b.x(), b.y(), b.z()),
            PlaceGeometry.distanceToBlock(p.eyeX(), p.eyeCrouchY(), p.eyeZ(), b.x(), b.y(), b.z()));
        if (distance > p.range() + reachLeniency) {
            fail(player, data, Math.min(3.0D, 1.0D + (distance - p.range())), String.format(Locale.ROOT,
                "type=far distance=%.3f range=%.2f", distance, p.range()));
            return;
        }

        boolean faceVisible = PlaceGeometry.faceVisible(b.faceX(), b.faceY(), b.faceZ(), p.eyeX(), p.eyeY(), p.eyeZ(),
            b.x(), b.y(), b.z(), faceEpsilon)
            || PlaceGeometry.faceVisible(b.faceX(), b.faceY(), b.faceZ(), p.eyeX(), p.eyeCrouchY(), p.eyeZ(),
            b.x(), b.y(), b.z(), faceEpsilon);
        if (!faceVisible) {
            fail(player, data, 1.5D, String.format(Locale.ROOT, "type=face face=%d,%d,%d eye=%.2f,%.2f,%.2f block=%d,%d,%d",
                b.faceX(), b.faceY(), b.faceZ(), p.eyeX(), p.eyeY(), p.eyeZ(), b.x(), b.y(), b.z()));
            return;
        }

        boolean looking = PlaceGeometry.rayHitsBlock(p.eyeX(), p.eyeY(), p.eyeZ(), state.yaw, state.pitch,
            p.range() + reachLeniency, b.x(), b.y(), b.z(), rayGrow)
            || PlaceGeometry.rayHitsBlock(p.eyeX(), p.eyeCrouchY(), p.eyeZ(), state.yaw, state.pitch,
            p.range() + reachLeniency, b.x(), b.y(), b.z(), rayGrow);
        if (!looking) {
            fail(player, data, 1.0D, String.format(Locale.ROOT, "type=rotation yaw=%.1f pitch=%.1f block=%d,%d,%d",
                state.yaw, state.pitch, b.x(), b.y(), b.z()));
            // Prevention: the block was placed without being looked at, so it is taken back.
            if (!isAlertOnly()) {
                plugin.getPreventionManager().undoPlacement(player, b.x(), b.y(), b.z(), b.faceX(), b.faceY(), b.faceZ());
            }
        }
    }

    private static double scale(Player player) {
        Attribute scale = attribute("scale");
        return value(player, scale, 1.0D);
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

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        states.remove(uniqueId);
    }
}
