package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Detects automated weapon switching around attacks (AutoWeapon / AttributeSwap / SilentSwap).
 *
 * Targets:
 *   - Meteor AutoWeapon (best weapon auto-selection)
 *   - Meteor AttributeSwap (swap weapon on hit tick for attribute exploitation)
 *   - Asteroide SilentSwapModule (swap→attack→swap-back)
 *   - MeteorPlus KillAuraPlus auto-switch
 *
 * This generalizes the existing mace-swap check to ALL weapons.
 *
 * Signals:
 *   1. Pre-attack swap ratio — slot change within 0-2 ticks before most attacks
 *   2. Swap-back pattern — A→B→A slot sequence around attacks (silent swap)
 *   3. Combined: high pre-swap rate + swap-back = automated swap system
 */
public final class AutoWeaponCheck extends Check {

    private int sessionMinTicks = 100;
    private int pingCutoffMs = 300;
    private int preSwapWindowTicks = 2;
    private int postSwapWindowTicks = 5;
    private int minAttacksForAnalysis = 12;
    private double suspiciousPreSwapRatio = 0.65;
    private double extremePreSwapRatio = 0.85;
    private double suspiciousSwapBackRatio = 0.50;
    private int analysisIntervalAttacks = 5; // run analysis every N attacks

    public AutoWeaponCheck(VectorGuardPlugin plugin) {
        super(plugin, "auto-weapon", "AutoWeapon", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 100);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        preSwapWindowTicks = thresholds.getInt("pre-swap-window-ticks", 2);
        postSwapWindowTicks = thresholds.getInt("post-swap-window-ticks", 5);
        minAttacksForAnalysis = thresholds.getInt("min-attacks-for-analysis", 12);
        suspiciousPreSwapRatio = thresholds.getDouble("suspicious-pre-swap-ratio", 0.65);
        extremePreSwapRatio = thresholds.getDouble("extreme-pre-swap-ratio", 0.85);
        suspiciousSwapBackRatio = thresholds.getDouble("suspicious-swap-back-ratio", 0.50);
        analysisIntervalAttacks = thresholds.getInt("analysis-interval-attacks", 5);
    }

    @Override
    public void onAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        // Track whether there was a slot change before this attack
        int preSwaps = data.getSlotChangesBeforeAttack(tick, preSwapWindowTicks);
        data.incrementTotalAttacksForSwap();
        if (preSwaps > 0) {
            data.incrementPreAttackSwapCount();
        }

        // Only run full analysis periodically
        int totalForSwap = data.getTotalAttacksForSwap();
        if (totalForSwap < minAttacksForAnalysis) return;
        if (totalForSwap % analysisIntervalAttacks != 0) return;

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Pre-attack swap ratio
        double preSwapRatio = (double) data.getPreAttackSwapCount() / totalForSwap;
        if (preSwapRatio >= extremePreSwapRatio) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "extremePreSwap=%.1f%%(%d/%d) ",
                preSwapRatio * 100, data.getPreAttackSwapCount(), totalForSwap));
        } else if (preSwapRatio >= suspiciousPreSwapRatio) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "highPreSwap=%.1f%%(%d/%d) ",
                preSwapRatio * 100, data.getPreAttackSwapCount(), totalForSwap));
        }

        // Signal 2: Swap-back pattern ratio
        double swapBackRatio = (double) data.getSwapBackCount() / totalForSwap;
        if (swapBackRatio >= suspiciousSwapBackRatio) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "swapBack=%.1f%%(%d/%d) ",
                swapBackRatio * 100, data.getSwapBackCount(), totalForSwap));
        }

        // Signal 3: Both pre-swap AND swap-back = strong indicator
        if (preSwapRatio >= suspiciousPreSwapRatio && swapBackRatio >= suspiciousSwapBackRatio) {
            evidence += 1.0;
            details.append("combo ");
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "attacks=%d preSwaps=%d swapBacks=%d",
                totalForSwap, data.getPreAttackSwapCount(), data.getSwapBackCount()));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    @Override
    public void onHeldItemChangePacket(Player player, PlayerData data, int slot, long timestampMillis, long tick) {
        // CheckManager already stored the new slot, so the slot we left is the previous one.
        int previousSlot = data.getPreviousHeldItemSlot();
        if (previousSlot < 0) return;

        // Swap-back: this change returns to the slot that was left right before the last attack.
        long lastAttack = data.getLastAttackTick();
        if (lastAttack >= 0 && tick - lastAttack >= 0 && tick - lastAttack <= postSwapWindowTicks
            && data.hasSwapAwayFromSlot(lastAttack, preSwapWindowTicks, slot)) {
            data.recordSwapBack(lastAttack);
        }

        data.recordHeldItemChangeDetailed(previousSlot, slot, tick);
    }
}
