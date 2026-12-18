package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

/** Looks for sustained attack rate and rapid place-attack cycles on the player's own crystals. */
public final class CrystalAuraCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 400;
    private int analysisWindowTicks = 100; // 5 seconds
    private double maxCrystalAttacksPerSecond = 12.0;
    private double extremeCrystalAttacksPerSecond = 18.0;
    private int maxPlaceBreakPairsPerWindow = 8;
    private int placeBreakMaxGapTicks = 3;
    private double fastBreakRatioThreshold = 0.50;
    private int minCrystalBreaksForAnalysis = 6;

    public CrystalAuraCheck(VectorGuardPlugin plugin) {
        super(plugin, "crystal-aura", "CrystalAura", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
        analysisWindowTicks = Math.clamp(thresholds.getInt("analysis-window-ticks", 100), 20, 200);
        maxCrystalAttacksPerSecond = thresholds.getDouble("max-crystal-attacks-per-second", 12.0);
        extremeCrystalAttacksPerSecond = thresholds.getDouble("extreme-crystal-attacks-per-second", 18.0);
        maxPlaceBreakPairsPerWindow = thresholds.getInt("max-place-break-pairs-per-window", 8);
        placeBreakMaxGapTicks = thresholds.getInt("place-break-max-gap-ticks", 3);
        fastBreakRatioThreshold = thresholds.getDouble("fast-break-ratio-threshold", 0.50);
        minCrystalBreaksForAnalysis = thresholds.getInt("min-crystal-breaks-for-analysis", 6);
    }

    @Override
    public void onCrystalAttack(Player player, PlayerData data, UUID crystalId, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;
        if (!data.recordCrystalAttack(crystalId, tick)) return;

        PlayerData.CrystalWindow window = data.getCrystalWindow(tick, analysisWindowTicks, placeBreakMaxGapTicks);
        int attacks = window.attacks();
        if (attacks < minCrystalBreaksForAnalysis) return;

        double attacksPerSecond = attacks / (analysisWindowTicks / 20.0);
        double rapidRatio = (double) window.rapidOwnBreaks() / attacks;
        boolean extremeRate = attacksPerSecond >= extremeCrystalAttacksPerSecond;
        if (extremeRate || (attacksPerSecond >= maxCrystalAttacksPerSecond
            && window.rapidOwnBreaks() >= maxPlaceBreakPairsPerWindow && rapidRatio >= fastBreakRatioThreshold)) {
            fail(player, data, extremeRate ? 2.5 : 1.5, String.format(Locale.ROOT,
                "crystalAPS=%.1f rapidOwnBreaks=%d/%d window=%dt",
                attacksPerSecond, window.rapidOwnBreaks(), attacks, analysisWindowTicks));
        }
    }
}
