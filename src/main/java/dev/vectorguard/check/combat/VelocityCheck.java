package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.KnockbackTracker;
import dev.vectorguard.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;
import java.util.Set;

/**
 * Detects Anti-Knockback / Velocity modification.
 *
 * Only knockback from a melee or projectile hit is verified. The server sends a ping right
 * behind the velocity packet and waits for the client's answer, then compares the travel the
 * client reports against the least travel vanilla physics allows (ground friction, full input
 * against the knockback). Axes that a wall or ceiling blocks, and states where knockback does
 * not move the player normally (liquids, cobwebs, ladders, vehicles, flight...), are not judged.
 *
 * Detection based on analysis of:
 * - Meteor Client Velocity.java (multiplies knockback to 0)
 * - MeteorPlus VelocityPlus (GrimCancel, GrimSkip — cancels/suppresses packets)
 */
public final class VelocityCheck extends Check {
    public static final int MAX_ATTRIBUTION_TICKS = 2;

    private static final Set<Material> MOTION_BLOCKS = Set.of(
        Material.COBWEB, Material.POWDER_SNOW, Material.SWEET_BERRY_BUSH,
        Material.HONEY_BLOCK, Material.SCAFFOLDING, Material.BUBBLE_COLUMN, Material.SOUL_SAND);

    private int sessionMinTicks = 60;
    private double minExpectedRatio = 0.15;
    private double minKnockbackMagnitude = 0.1;
    private double minExpectedDisplacement = 0.1;
    private double maxOpposingAccel = 0.2;
    private int measureTicks = 6;
    private int ackTimeoutTicks = 40;
    private int pingCutoffMs = 400;

    public VelocityCheck(VectorGuardPlugin plugin) {
        super(plugin, "velocity", "Velocity", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        minExpectedRatio = thresholds.getDouble("min-expected-ratio", 0.15);
        minKnockbackMagnitude = thresholds.getDouble("min-knockback-magnitude", 0.1);
        minExpectedDisplacement = thresholds.getDouble("min-expected-displacement", 0.1);
        maxOpposingAccel = thresholds.getDouble("max-opposing-accel", 0.2);
        measureTicks = Math.max(1, thresholds.getInt("measure-ticks", 6));
        ackTimeoutTicks = Math.max(measureTicks + 1, thresholds.getInt("ack-timeout-ticks", 40));
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        KnockbackTracker tracker = data.getKnockback();
        if (tracker.getPhase() != KnockbackTracker.Phase.IDLE && isMotionRestricted(player)) {
            tracker.cancel();
            return;
        }

        KnockbackTracker.Measurement m = tracker.poll(tick, measureTicks, ackTimeoutTicks);
        if (m == null) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        double kbHorizontal = m.kbHorizontal();
        if (Math.sqrt(kbHorizontal * kbHorizontal + m.kbY() * m.kbY()) < minKnockbackMagnitude) return;

        World world = player.getWorld();
        boolean horizontalBlocked = isHorizontallyBlocked(world, m);
        boolean verticalBlocked = isVerticallyBlocked(world, m);

        KnockbackModel.Verdict verdict = KnockbackModel.judge(kbHorizontal, m.kbY(), m.travelled(), m.rise(), m.ticks(),
            horizontalBlocked, verticalBlocked, maxOpposingAccel, minExpectedDisplacement, minExpectedRatio);

        String details = String.format(Locale.ROOT,
            "kb=%.3f/%.3f travel=%.3f/%.3f rise=%.3f/%.3f hRatio=%.2f vRatio=%.2f ticks=%d ack=%dt blocked=%s%s",
            kbHorizontal, m.kbY(), m.travelled(), verdict.expectedHorizontal(), m.rise(), verdict.expectedRise(),
            verdict.horizontalRatio(), verdict.verticalRatio(), m.ticks(), m.ackDelayTicks(),
            horizontalBlocked ? "h" : "-", verticalBlocked ? "v" : "-");

        if (!verdict.flag()) {
            if (verdict.judged() && plugin.getDebugManager().isDebugEnabled(player.getUniqueId())) {
                plugin.getDebugManager().publishDebug(player, getDisplayName(), "ok " + details);
            }
            return;
        }

        double evidence = 1.0 + (1.0 - Math.min(1.0, verdict.worstRatio())) * 2.0;
        fail(player, data, evidence, details);
    }

    /** States in which knockback does not move a vanilla player the normal way. */
    static boolean isMotionRestricted(Player player) {
        if (player.isDead() || player.isFlying() || player.isGliding() || player.isInsideVehicle()
            || player.isRiptiding() || player.isSwimming() || player.isInWater() || player.isInLava()
            || player.isClimbing() || player.isSleeping()) {
            return true;
        }
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return true;
        }
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) {
            return true;
        }

        Block feet = player.getLocation().getBlock();
        return MOTION_BLOCKS.contains(feet.getType())
            || MOTION_BLOCKS.contains(feet.getRelative(0, 1, 0).getType())
            || MOTION_BLOCKS.contains(feet.getRelative(0, -1, 0).getType());
    }

    /** Samples the feet and head levels of the player's box along the knockback direction. */
    private static boolean isHorizontallyBlocked(World world, KnockbackTracker.Measurement m) {
        double horizontal = m.kbHorizontal();
        if (horizontal < 1.0E-6) return false;
        double ux = m.kbX() / horizontal;
        double uz = m.kbZ() / horizontal;

        for (double distance : new double[]{0.4, 0.8}) {
            for (double side : new double[]{-0.29, 0.0, 0.29}) {
                double x = m.startX() + ux * distance - uz * side;
                double z = m.startZ() + uz * distance + ux * side;
                for (double dy : new double[]{0.1, 1.0, 1.7}) {
                    if (!world.getBlockAt(floor(x), floor(m.startY() + dy), floor(z)).isPassable()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isVerticallyBlocked(World world, KnockbackTracker.Measurement m) {
        double top = m.startY() + 1.8 + Math.max(0.0, m.kbY());
        for (double dx : new double[]{-0.29, 0.29}) {
            for (double dz : new double[]{-0.29, 0.29}) {
                if (!world.getBlockAt(floor(m.startX() + dx), floor(top), floor(m.startZ() + dz)).isPassable()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
