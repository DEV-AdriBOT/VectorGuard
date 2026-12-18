package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Detects inhuman inventory manipulation patterns.
 *
 * Targets:
 *   - Meteor AutoTotem (instant offhand equip), Offhand, AutoWeapon
 *   - MeteorPlus KillAuraPlus (auto-switch)
 *   - Asteroide SilentSwapModule, ChestStealerModule
 *   - Meteorist ZAutoTotem (delay=0 inventory manipulation)
 *
 * Signals:
 *   1. Click rate — sustained inventory clicks/second exceeding human capability
 *   2. Combat inventory — inventory manipulation while in active combat
 *   3. Sequential slot iteration — chest stealer signature (slots iterated in order)
 *   4. Burst manipulation — sudden rapid burst of clicks in short window
 */
public final class InventoryCleanerCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 400;
    private double suspiciousClickRate = 10.0;  // clicks/second
    private double extremeClickRate = 18.0;
    private long clickRateWindowMs = 2000;
    private long combatWindowMs = 2000;         // "in combat" = took/dealt damage within this
    private int combatClickThreshold = 6;       // clicks while in combat window
    private int sequentialSlotThreshold = 4;    // sequential slot runs to flag
    private long sequentialWindowMs = 3000;
    private int burstThreshold = 8;             // clicks in burst window
    private long burstWindowMs = 500;

    public InventoryCleanerCheck(VectorGuardPlugin plugin) {
        super(plugin, "inventory-cleaner", "InventoryCleaner", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
        suspiciousClickRate = thresholds.getDouble("suspicious-click-rate", 10.0);
        extremeClickRate = thresholds.getDouble("extreme-click-rate", 18.0);
        clickRateWindowMs = thresholds.getLong("click-rate-window-ms", 2000);
        combatWindowMs = thresholds.getLong("combat-window-ms", 2000);
        combatClickThreshold = thresholds.getInt("combat-click-threshold", 6);
        sequentialSlotThreshold = thresholds.getInt("sequential-slot-threshold", 4);
        sequentialWindowMs = thresholds.getLong("sequential-window-ms", 3000);
        burstThreshold = thresholds.getInt("burst-threshold", 8);
        burstWindowMs = thresholds.getLong("burst-window-ms", 500);
    }

    @Override
    public void onInventoryClickPacket(Player player, PlayerData data, int slot, int button, int windowId,
                                        long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        data.recordInventoryClickTimestamp(timestampMillis);

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Sustained click rate
        double clickRate = data.getInventoryClickRate(timestampMillis, clickRateWindowMs);
        if (clickRate >= extremeClickRate) {
            evidence += 2.5;
            details.append(String.format(Locale.ROOT, "extremeClickRate=%.1f/s ", clickRate));
        } else if (clickRate >= suspiciousClickRate) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "highClickRate=%.1f/s ", clickRate));
        }

        // Signal 2: Inventory manipulation during combat
        long lastDamage = data.getLastDamageTakenMillis();
        long lastAttackTime = data.getLastAttackTick() > 0 ? timestampMillis : 0; // approximate
        boolean inCombat = (timestampMillis - lastDamage <= combatWindowMs)
            || (timestampMillis - Math.max(lastDamage, 0) <= combatWindowMs);

        if (inCombat) {
            int combatClicks = data.countInventoryClicksSince(timestampMillis - combatWindowMs);
            if (combatClicks >= combatClickThreshold) {
                evidence += 1.0;
                details.append(String.format(Locale.ROOT, "combatInvClicks=%d ", combatClicks));
            }
        }

        // Signal 3: Sequential slot iteration (chest stealer pattern)
        int seqRuns = data.getSequentialSlotRuns(timestampMillis - sequentialWindowMs);
        if (seqRuns >= sequentialSlotThreshold) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "seqSlotRuns=%d ", seqRuns));
        }

        // Signal 4: Burst manipulation (many clicks in very short window)
        double burstRate = data.getInventoryClickRate(timestampMillis, burstWindowMs);
        int burstClicks = data.countInventoryClicksSince(timestampMillis - burstWindowMs);
        if (burstClicks >= burstThreshold) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "burst=%d/%dms ", burstClicks, burstWindowMs));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "slot=%d win=%d rate=%.1f/s",
                slot, windowId, clickRate));
            fail(player, data, evidence, details.toString().trim());
        }
    }
}
