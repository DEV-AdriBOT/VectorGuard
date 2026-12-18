package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Locale;

public final class ReachCheck extends Check {
    private double baseReach;
    private double hardCap;
    private double wallsReach;
    private double sprintBonus;
    private double pingLeniencyPer100Ms;
    private double movingTargetBonus;
    private int pingCutoff;

    // Hardened
    private static final long MIN_SESSION_TICKS = 40;
    private static final double HITBOX_EXPANSION = 0.1;

    public ReachCheck(VectorGuardPlugin plugin) {
        super(plugin, "reach", "Reach", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        baseReach = readDouble(thresholds, "base-reach", 3.05D);
        hardCap = readDouble(thresholds, "hard-cap", 3.65D);
        wallsReach = readDouble(thresholds, "walls-reach", 2.95D);
        sprintBonus = readDouble(thresholds, "sprint-bonus", 0.15D);
        pingLeniencyPer100Ms = readDouble(thresholds, "ping-leniency-per-100ms", 0.08D);
        movingTargetBonus = readDouble(thresholds, "moving-target-bonus", 0.08D);
        pingCutoff = readInt(thresholds, "ping-cutoff-ms", 280);
    }

    /**
     * Uses packet-level attack instead of Bukkit EntityDamageByEntityEvent.
     * Paper blocks out-of-range hits server-side, so the Bukkit event never fires
     * for reach hacking — making a Bukkit-only check useless. By hooking the raw
     * INTERACT_ENTITY packet we see every attack attempt regardless of server validation.
     */
    @Override
    public void onAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
        if (player.isInsideVehicle() || player.isGliding()) {
            return;
        }

        // Creative players have a longer interaction range than survival.
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        if (isLatencyUnsafe(player, data, pingCutoff)) {
            return;
        }

        if (data.getSessionTicks(tick) < MIN_SESSION_TICKS) {
            return;
        }

        // Resolve entity from ID — search nearby entities
        Entity victim = resolveEntity(player, entityId);
        if (victim == null || !player.getWorld().equals(victim.getWorld())) {
            return;
        }

        // Use position interpolation for attacker eye position
        int latencyTicks = Math.max(1, player.getPing() / 50);
        PositionSnapshot attackerSnap = data.getInterpolatedPosition(tick - latencyTicks);

        Location eye;
        if (attackerSnap != null) {
            eye = new Location(player.getWorld(), attackerSnap.x(), attackerSnap.y() + player.getEyeHeight(), attackerSnap.z());
        } else {
            eye = player.getEyeLocation();
        }

        // Expand hitbox slightly to account for interpolation error
        BoundingBox box = victim.getBoundingBox().expand(HITBOX_EXPANSION);
        Vector eyeVector = eye.toVector();

        Vector closest = new Vector(
            clamp(eyeVector.getX(), box.getMinX(), box.getMaxX()),
            clamp(eyeVector.getY(), box.getMinY(), box.getMaxY()),
            clamp(eyeVector.getZ(), box.getMinZ(), box.getMaxZ())
        );

        double distance = eyeVector.distance(closest);
        double allowed = computeAllowedReach(player, victim);

        if (distance <= allowed) {
            return;
        }

        boolean obstructed = isObstructed(player.getWorld(), eye, closest);
        if (obstructed && distance > wallsReach) {
            double evidence = 1.25D + (distance - wallsReach) * 2.0D;
            fail(player, data, evidence, "blocked-los distance=" + format(distance) + " walls=" + format(wallsReach)
                + " ping=" + player.getPing() + " interp=" + (attackerSnap != null));
            return;
        }

        if (distance > hardCap) {
            double evidence = 1.5D + (distance - hardCap) * 2.25D;
            fail(player, data, evidence, "hard-cap distance=" + format(distance) + " cap=" + format(hardCap)
                + " ping=" + player.getPing());
            return;
        }

        double evidence = 0.85D + (distance - allowed) * 2.1D;
        fail(player, data, evidence, "distance=" + format(distance) + ", allowed=" + format(allowed)
            + ", obstructed=" + obstructed + ", ping=" + player.getPing());
    }

    private Entity resolveEntity(Player player, int entityId) {
        // Search nearby entities — reach hacks typically work within 6-10 blocks
        for (Entity entity : player.getNearbyEntities(12, 12, 12)) {
            if (entity.getEntityId() == entityId) {
                return entity;
            }
        }
        return null;
    }

    private double computeAllowedReach(Player attacker, Entity victim) {
        double allowed = baseReach;

        if (attacker.isSprinting()) {
            allowed += sprintBonus;
        }

        double speed = victim.getVelocity().length();
        if (speed > 0.12D) {
            allowed += movingTargetBonus;
        }

        allowed += (Math.max(0, attacker.getPing()) / 100.0D) * pingLeniencyPer100Ms;
        return Math.min(allowed, hardCap);
    }

    private boolean isObstructed(World world, Location eye, Vector target) {
        Vector direction = target.clone().subtract(eye.toVector());
        double maxDistance = direction.length();
        if (maxDistance <= 1.0E-4) {
            return false;
        }

        direction.normalize();
        RayTraceResult result = world.rayTraceBlocks(eye, direction, maxDistance, FluidCollisionMode.NEVER, true);
        return result != null;
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private int readInt(ConfigurationSection section, String key, int fallback) {
        return section == null ? fallback : section.getInt(key, fallback);
    }

    private double readDouble(ConfigurationSection section, String key, double fallback) {
        return section == null ? fallback : section.getDouble(key, fallback);
    }

    private String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
