package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.analytics.RotationAnalyticsEngine;
import dev.vectorguard.analytics.model.AimError;
import dev.vectorguard.analytics.model.RotationWindowMetrics;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.RotationSample;
import dev.vectorguard.util.StatsUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AimbotCheckV1 extends Check {
    private final RotationAnalyticsEngine analytics = new RotationAnalyticsEngine();

    private int minRotationSamples;
    private int analysisWindowTicks;
    private double maxAttackDistance;
    private int pingCutoffMs;

    private double maxYawAccel;
    private double snapYawDelta;
    private double snapAlignmentError;

    private double smoothStdDevMax;
    private double smoothMeanMin;

    private int precisionSampleSize;
    private double precisionMedianMax;
    private double precisionP90Max;

    private int rapidSwitchWindowTicks;
    private int rapidSwitchThreshold;

    // Hardened detection params
    private static final long MIN_SESSION_TICKS = 60; // ~3 seconds before checking
    private static final long FLAG_COOLDOWN_MS = 250;  // min ms between flags per player
    private static final int GCD_SAMPLE_SIZE = 12;

    public AimbotCheckV1(VectorGuardPlugin plugin) {
        super(plugin, "aimbot-v1", "Aimbot (v1)", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        minRotationSamples = readInt(thresholds, "min-rotation-samples", 6);
        analysisWindowTicks = readInt(thresholds, "analysis-window-ticks", 8);
        maxAttackDistance = readDouble(thresholds, "max-attack-distance", 6.0D);
        pingCutoffMs = readInt(thresholds, "ping-cutoff-ms", 250);

        maxYawAccel = readDouble(thresholds, "max-yaw-accel", 38.0D);
        snapYawDelta = readDouble(thresholds, "snap-yaw-delta", 35.0D);
        snapAlignmentError = readDouble(thresholds, "snap-alignment-error", 1.35D);

        smoothStdDevMax = readDouble(thresholds, "smooth-stddev-max", 0.55D);
        smoothMeanMin = readDouble(thresholds, "smooth-mean-min", 5.5D);

        precisionSampleSize = readInt(thresholds, "precision-sample-size", 24);
        precisionMedianMax = readDouble(thresholds, "precision-median-max", 0.75D);
        precisionP90Max = readDouble(thresholds, "precision-p90-max", 1.25D);

        rapidSwitchWindowTicks = readInt(thresholds, "rapid-switch-window-ticks", 10);
        rapidSwitchThreshold = readInt(thresholds, "rapid-switch-threshold", 3);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (!isViableContext(player, data, victim)) {
            return;
        }

        // Session minimum: don't flag players who just joined
        if (data.getSessionTicks(tick) < MIN_SESSION_TICKS) {
            return;
        }

        // Cooldown between flags for this player
        if (timestampMillis - data.getLastFlaggedMillis() < FLAG_COOLDOWN_MS) {
            return;
        }

        // Exclude if player just took damage (combat flinch)
        if (timestampMillis - data.getLastDamageTakenMillis() < 300L) {
            return;
        }

        List<RotationSample> rotations = data.getRecentRotations(tick, analysisWindowTicks);
        if (rotations.size() < minRotationSamples) {
            return;
        }

        RotationWindowMetrics metrics = analytics.analyze(rotations);
        AimError aimError = analytics.computeAimError(player, victim);

        data.addAlignmentError(aimError.totalError());

        double evidence = 0.0D;
        int triggerCount = 0;
        List<String> reasons = new ArrayList<>();

        if (metrics.maxAbsYawAcceleration() >= maxYawAccel && aimError.totalError() <= snapAlignmentError) {
            evidence += 1.25D;
            triggerCount++;
            reasons.add("accel");
        }

        if (metrics.maxAbsYawDelta() >= snapYawDelta && metrics.lastAbsYawDelta() <= 3.0D && aimError.totalError() <= snapAlignmentError) {
            evidence += 1.00D;
            triggerCount++;
            reasons.add("snap-hit");
        }

        if (metrics.yawDeltaStdDev() <= smoothStdDevMax && metrics.meanAbsYawDelta() >= smoothMeanMin && aimError.totalError() <= 2.0D) {
            evidence += 0.85D;
            triggerCount++;
            reasons.add("smooth-curve");
        }

        List<Double> recentErrors = data.getRecentAlignmentErrors(precisionSampleSize);
        if (recentErrors.size() >= precisionSampleSize) {
            double median = StatsUtil.percentile(recentErrors, 50.0D);
            double p90 = StatsUtil.percentile(recentErrors, 90.0D);
            if (median <= precisionMedianMax && p90 <= precisionP90Max) {
                evidence += 0.75D;
                triggerCount++;
                reasons.add("subhuman-precision");
            }
        }

        int rapidSwitches = data.getRapidTargetSwitchCount(tick, rapidSwitchWindowTicks);
        if (rapidSwitches >= rapidSwitchThreshold && aimError.totalError() <= 2.0D) {
            evidence += 0.50D;
            triggerCount++;
            reasons.add("rapid-switch");
        }

        double cps = data.getCps(timestampMillis, 1000L);
        if (cps >= 11.0D && aimError.totalError() <= 1.2D) {
            evidence += 0.40D;
            triggerCount++;
            reasons.add("high-cps-precision");
        }

        // GCD sensitivity analysis – constant GCD suggests artificial rotation
        double gcd = data.computeRotationGcd(GCD_SAMPLE_SIZE);
        if (gcd > 0.01 && gcd < 0.1) {
            // Very small but consistent GCD = likely sensitivity-locked rotation
            evidence += 0.35D;
            triggerCount++;
            reasons.add("gcd-locked=" + format(gcd));
        }

        // Require multiple independent signals for lower false positive risk.
        if (triggerCount < 2 || evidence < 1.50D) {
            return;
        }

        data.setLastFlaggedMillis(timestampMillis);

        String details = "yawStd=" + format(metrics.yawDeltaStdDev())
            + ", meanYaw=" + format(metrics.meanAbsYawDelta())
            + ", maxYaw=" + format(metrics.maxAbsYawDelta())
            + ", maxAccel=" + format(metrics.maxAbsYawAcceleration())
            + ", aimErr=" + format(aimError.totalError())
            + ", cps=" + format(cps)
            + ", switches=" + rapidSwitches
            + ", session=" + data.getSessionTicks(tick)
            + ", attacks=" + data.getTotalAttacks()
            + ", reasons=" + reasons;

        fail(player, data, evidence, details);
    }

    private boolean isViableContext(Player player, PlayerData data, Entity victim) {
        if (!player.isOnline() || player.isDead() || victim.isDead()) {
            return false;
        }

        if (!player.getWorld().equals(victim.getWorld())) {
            return false;
        }

        if (isLatencyUnsafe(player, data, pingCutoffMs)) {
            return false;
        }

        if (player.isFlying() || player.isInsideVehicle() || player.isGliding() || player.isRiptiding() || player.isSwimming()) {
            return false;
        }

        double distanceSq = player.getLocation().distanceSquared(victim.getLocation());
        return distanceSq <= maxAttackDistance * maxAttackDistance;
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
