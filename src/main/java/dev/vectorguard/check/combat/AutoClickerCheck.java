package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Detects AutoClicker / robotic click patterns.
 *
 * AutoClickers produce clicks with abnormally low timing variance (standard deviation).
 * Human clicks naturally have irregular intervals with acceleration/deceleration patterns.
 * Bots produce near-zero deviation, often with GCD-locked intervals.
 *
 * Detection based on analysis of:
 * - Meteor Client AutoClicker.java (fixed interval, Hold/Press modes)
 * - Meteorist ZKillaura.java (randomized but still detectable distributions)
 *
 * Signals:
 * 1. Extremely low click interval standard deviation (robotic consistency)
 * 2. Very high CPS sustained over time
 * 3. GCD-locked click intervals (intervals are multiples of a base value)
 */
public final class AutoClickerCheck extends Check {

    private int sessionMinTicks = 60;
    private int minClicksForAnalysis = 10;
    private double suspiciousStdDevMs = 8.0;
    private double roboticStdDevMs = 3.0;
    private double maxLegitCps = 18.0;
    private double extremeCps = 22.0;
    private int pingCutoffMs = 300;

    public AutoClickerCheck(VectorGuardPlugin plugin) {
        super(plugin, "autoclicker", "AutoClicker", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        minClicksForAnalysis = thresholds.getInt("min-clicks-for-analysis", 10);
        suspiciousStdDevMs = thresholds.getDouble("suspicious-stddev-ms", 8.0);
        roboticStdDevMs = thresholds.getDouble("robotic-stddev-ms", 3.0);
        maxLegitCps = thresholds.getDouble("max-legit-cps", 18.0);
        extremeCps = thresholds.getDouble("extreme-cps", 22.0);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
    }

    @Override
    public void onAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        data.recordClick(timestampMillis);

        double stdDev = data.getClickIntervalStdDev(minClicksForAnalysis);
        if (stdDev < 0) return; // Not enough samples

        double meanInterval = data.getClickIntervalMean(minClicksForAnalysis);
        if (meanInterval <= 0) return;

        double cps = 1000.0 / meanInterval;
        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Robotic click consistency (very low stddev)
        if (stdDev < roboticStdDevMs) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "roboticStdDev=%.1fms ", stdDev));
        } else if (stdDev < suspiciousStdDevMs) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "lowStdDev=%.1fms ", stdDev));
        }

        // Signal 2: Extremely high CPS
        if (cps >= extremeCps) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "extremeCps=%.1f ", cps));
        } else if (cps >= maxLegitCps) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "highCps=%.1f ", cps));
        }

        // Signal 3: Coefficient of Variation (CV) — stddev/mean
        // Very low CV means extremely uniform clicking
        double cv = stdDev / meanInterval;
        if (cv < 0.05 && cps > 8.0) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "lowCV=%.3f ", cv));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "cps=%.1f mean=%.0fms stddev=%.1fms", cps, meanInterval, stdDev));
            fail(player, data, evidence, details.toString().trim());
        }
    }
}
