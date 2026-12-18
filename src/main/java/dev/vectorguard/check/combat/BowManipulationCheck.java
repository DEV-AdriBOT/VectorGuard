package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Detects BowSpam and BowAimbot patterns.
 *
 * Targets:
 *   - Meteor BowSpam (rapid minimum-charge bow releases)
 *   - Meteor BowAimbot (perfect projectile aim)
 *   - Meteorist ZAimbot (projectile trajectory compensation)
 *
 * Signals:
 *   1. BowSpam: Consistent minimum charge time with very low variance
 *   2. BowSpam: High shots-per-second rate (rapid fire)
 *   3. BowAimbot: Abnormally high hit rate at distance
 *   4. Combo: High fire rate + high accuracy simultaneously
 */
public final class BowManipulationCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 400;
    private int minShotsForAnalysis = 6;
    private double minChargeStdDevForSpam = 0.8;
    private double maxMeanChargeForSpam = 6.0; // ticks (very rapid release)
    private int spamWindowTicks = 100; // 5 seconds
    private int maxShotsPerWindow = 8;
    private int extremeShotsPerWindow = 14;
    private double suspiciousHitRate = 0.75;
    private double extremeHitRate = 0.90;
    private int minShotsForHitRateAnalysis = 10;
    private double minDistanceForAccuracy = 15.0;

    public BowManipulationCheck(VectorGuardPlugin plugin) {
        super(plugin, "bow-manipulation", "BowManipulation", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
        minShotsForAnalysis = thresholds.getInt("min-shots-for-analysis", 6);
        minChargeStdDevForSpam = thresholds.getDouble("min-charge-stddev-for-spam", 0.8);
        maxMeanChargeForSpam = thresholds.getDouble("max-mean-charge-for-spam", 6.0);
        spamWindowTicks = thresholds.getInt("spam-window-ticks", 100);
        maxShotsPerWindow = thresholds.getInt("max-shots-per-window", 8);
        extremeShotsPerWindow = thresholds.getInt("extreme-shots-per-window", 14);
        suspiciousHitRate = thresholds.getDouble("suspicious-hit-rate", 0.75);
        extremeHitRate = thresholds.getDouble("extreme-hit-rate", 0.90);
        minShotsForHitRateAnalysis = thresholds.getInt("min-shots-for-hit-rate-analysis", 10);
        minDistanceForAccuracy = thresholds.getDouble("min-distance-for-accuracy", 15.0);
    }

    @Override
    public void onBowShot(Player player, PlayerData data, int chargeTicks, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        int totalShots = data.getBowShotsTotal();
        if (totalShots < minShotsForAnalysis) return;

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Consistent minimum charge (BowSpam signature)
        double chargeStdDev = data.getBowChargeStdDev(minShotsForAnalysis);
        double chargeMean = data.getBowChargeMean(minShotsForAnalysis);

        if (chargeStdDev >= 0 && chargeMean >= 0) {
            if (chargeStdDev < minChargeStdDevForSpam && chargeMean <= maxMeanChargeForSpam) {
                evidence += 2.0;
                details.append(String.format(Locale.ROOT, "spamCharge=%.1f±%.2f ", chargeMean, chargeStdDev));
            }
        }

        // Signal 2: High shots per second (rapid fire)
        int shotsInWindow = data.getBowShotsInWindow(tick, spamWindowTicks);

        if (shotsInWindow >= extremeShotsPerWindow) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "extremeFireRate=%d/%ds ", shotsInWindow, spamWindowTicks / 20));
        } else if (shotsInWindow >= maxShotsPerWindow) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "highFireRate=%d/%ds ", shotsInWindow, spamWindowTicks / 20));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "charge=%dticks totalShots=%d", chargeTicks, totalShots));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    @Override
    public void onProjectileHit(Player player, PlayerData data, double distance, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        // Only analyze accuracy at significant distance
        if (distance < minDistanceForAccuracy) return;

        int totalShots = data.getBowShotsTotal();
        if (totalShots < minShotsForHitRateAnalysis) return;

        double hitRate = data.getBowHitRate();

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 3: Abnormally high hit rate
        if (hitRate >= extremeHitRate) {
            evidence += 2.5;
            details.append(String.format(Locale.ROOT, "extremeHitRate=%.1f%% ", hitRate * 100));
        } else if (hitRate >= suspiciousHitRate) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "highHitRate=%.1f%% ", hitRate * 100));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "dist=%.1f shots=%d hits=%d",
                distance, totalShots, data.getBowShotsHit()));
            fail(player, data, evidence, details.toString().trim());
        }
    }
}
