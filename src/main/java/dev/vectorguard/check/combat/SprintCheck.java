package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import dev.vectorguard.data.KnockbackTracker;
import dev.vectorguard.data.model.PositionSnapshot;
import org.bukkit.Material;
import org.bukkit.block.Block;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects illegal sprint manipulation during combat.
 *
 * In vanilla Minecraft, sprinting is stopped when hitting an entity (KeepSprint bypass),
 * and sprinting backwards/sideways is impossible. Sprint-hacking modules remove
 * these restrictions.
 *
 * Detection based on analysis of:
 * - Meteor Client Sprint.java (KeepSprint, Rage mode — backwards/sideways sprint)
 * - UnsprintOnHit pattern (STOP_SPRINT → ATTACK → START_SPRINT sandwiching)
 *
 * Signals:
 * 1. Sprinting while moving backwards on the ground for several ticks in a row (impossible in vanilla).
 *    Movement comes from the client's own positions; the server-side velocity of a player is stale
 *    and mostly holds the last knockback. Air ticks, ice, recent hits and knockback are not judged,
 *    since momentum there legitimately carries a player against the way they look.
 * 2. Sprint never breaks during continuous combat (KeepSprint). Off by default: vanilla can restore
 *    sprint within the same tick, so the server often never sees it break.
 * 3. Sprint toggle patterns correlated with attack timing. Off by default: W-tapping is legitimate.
 */
public final class SprintCheck extends Check {
    private static final Set<Material> SLIPPERY = Set.of(
        Material.ICE, Material.PACKED_ICE, Material.BLUE_ICE, Material.FROSTED_ICE, Material.SLIME_BLOCK);

    private int sessionMinTicks = 60;
    private double backwardsAngleMin = 110.0;
    private double backwardsMinSpeed = 0.15;
    private int backwardsTicksRequired = 5;
    private long damageExemptMs = 1500L;
    private boolean keepSprintEnabled;
    private int keepSprintHitsThreshold = 5;
    private boolean togglePatternEnabled;
    private int sprintToggleAttackWindowTicks = 3;
    private int sprintToggleThreshold = 3;
    private int pingCutoffMs = 300;
    private final Map<UUID, SprintMotion.Streak> backwardsStreaks = new ConcurrentHashMap<>();

    public SprintCheck(VectorGuardPlugin plugin) {
        super(plugin, "sprint", "Sprint", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        backwardsAngleMin = thresholds.getDouble("backwards-angle-min", 110.0);
        backwardsMinSpeed = thresholds.getDouble("backwards-min-speed", 0.15);
        backwardsTicksRequired = Math.max(1, thresholds.getInt("backwards-ticks-required", 5));
        damageExemptMs = thresholds.getLong("damage-exempt-ms", 1500L);
        keepSprintEnabled = thresholds.getBoolean("keep-sprint-enabled", false);
        keepSprintHitsThreshold = thresholds.getInt("keep-sprint-hits-threshold", 5);
        togglePatternEnabled = thresholds.getBoolean("toggle-pattern-enabled", false);
        sprintToggleAttackWindowTicks = thresholds.getInt("sprint-toggle-attack-window-ticks", 3);
        sprintToggleThreshold = thresholds.getInt("sprint-toggle-threshold", 3);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        data.recordSprintState(player.isSprinting(), tick);
        checkSprintDirection(player, data);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        if (togglePatternEnabled) {
            checkTogglePattern(player, data, timestampMillis, tick);
        }

        // Vanilla breaks sprint on a knockback hit; only recent attacks count, not the session total
        if (keepSprintEnabled && player.isSprinting()) {
            int recentAttacks = (int) Math.round(data.getCps(timestampMillis, 5000L) * 5.0);
            long lastToggleTick = data.getLastSprintToggleTick();
            long ticksSinceToggle = lastToggleTick < 0 ? tick : tick - lastToggleTick;
            if (recentAttacks >= keepSprintHitsThreshold && ticksSinceToggle > 40) {
                fail(player, data, 1.0,
                    String.format(Locale.ROOT, "keepSprint attacks5s=%d noToggleTicks=%d", recentAttacks, ticksSinceToggle));
            }
        }
    }

    private void checkTogglePattern(Player player, PlayerData data, long timestampMillis, long tick) {
        // Decay sprint toggle counter if no events for 5+ seconds
        long lastToggleEventMs = data.getLastSprintToggleAroundAttackTick();
        if (lastToggleEventMs > 0 && timestampMillis - lastToggleEventMs > 5000) {
            data.resetSprintToggleAroundAttack();
        }

        long lastToggle = data.getLastSprintToggleTick();
        if (lastToggle > 0 && tick - lastToggle <= sprintToggleAttackWindowTicks) {
            data.incrementSprintToggleAroundAttack();
        }

        int toggleCount = data.getSprintToggleAroundAttack();
        if (toggleCount >= sprintToggleThreshold) {
            data.resetSprintToggleAroundAttack();
            fail(player, data, 1.5,
                String.format(Locale.ROOT, "sprintToggleAttack=%d pattern=unsprint→attack→sprint", toggleCount));
        }
    }

    private void checkSprintDirection(Player player, PlayerData data) {
        SprintMotion.Streak streak = backwardsStreaks.computeIfAbsent(player.getUniqueId(), id -> new SprintMotion.Streak());

        List<PositionSnapshot> history = data.getPositionHistory();
        if (history.size() < 2) {
            streak.record(false, false, backwardsTicksRequired);
            return;
        }

        PositionSnapshot previous = history.get(history.size() - 2);
        PositionSnapshot current = history.get(history.size() - 1);
        double dx = current.x() - previous.x();
        double dz = current.z() - previous.z();
        double speed = Math.sqrt(dx * dx + dz * dz);

        boolean judged = player.isSprinting() && current.sprinting()
            && previous.onGround() && current.onGround()
            && speed >= backwardsMinSpeed
            && System.currentTimeMillis() - data.getLastDamageTakenMillis() > damageExemptMs
            && data.getKnockback().getPhase() == KnockbackTracker.Phase.IDLE
            && !VelocityCheck.isMotionRestricted(player)
            && !isSlippery(player);

        double angle = judged ? SprintMotion.angleToLook(dx, dz, current.yaw()) : 0.0;
        if (streak.record(judged, angle > backwardsAngleMin, backwardsTicksRequired)) {
            fail(player, data, 1.0, String.format(Locale.ROOT,
                "backwardsSprint angle=%.1f° speed=%.3f groundTicks=%d", angle, speed, backwardsTicksRequired));
        }
    }

    private static boolean isSlippery(Player player) {
        Block below = player.getLocation().getBlock().getRelative(0, -1, 0);
        return SLIPPERY.contains(below.getType()) || SLIPPERY.contains(below.getRelative(0, -1, 0).getType());
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        backwardsStreaks.remove(uniqueId);
    }
}
