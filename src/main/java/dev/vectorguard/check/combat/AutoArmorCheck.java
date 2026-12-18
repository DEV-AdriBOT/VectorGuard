package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Locale;

/**
 * Detects automated armor equipping (AutoArmor).
 *
 * Targets:
 *   - Meteor AutoArmor (best armor auto-equip, anti-break at 10 durability)
 *   - Meteorist ZAutoTotem (inventory manipulation during combat)
 *
 * Signals:
 *   1. Armor slot manipulation during combat (swap armor while taking/dealing damage)
 *   2. Rapid armor swaps — multiple armor pieces changed in short window
 *   3. Anti-break pattern — armor removed at exactly critical durability
 *   4. Combat armor optimization — armor changes perfectly timed with combat events
 */
public final class AutoArmorCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 300;
    private long combatWindowMs = 2000;
    private long armorSwapWindowMs = 5000;
    private int suspiciousArmorSwaps = 3;
    private int extremeArmorSwaps = 6;
    private int antiBreakDurability = 11; // flag if armor removed at <= this durability
    private int antiBreakPatternThreshold = 2;

    // Armor slot range (36-39 in MC protocol: boots=36, leggings=37, chest=38, helmet=39)
    // In Bukkit ClickWindow, armor slots are 5-8 (helmet=5, chest=6, leggings=7, boots=8)
    private static final int ARMOR_SLOT_MIN = 5;
    private static final int ARMOR_SLOT_MAX = 8;

    public AutoArmorCheck(VectorGuardPlugin plugin) {
        super(plugin, "auto-armor", "AutoArmor", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        combatWindowMs = thresholds.getLong("combat-window-ms", 2000);
        armorSwapWindowMs = thresholds.getLong("armor-swap-window-ms", 5000);
        suspiciousArmorSwaps = thresholds.getInt("suspicious-armor-swaps", 3);
        extremeArmorSwaps = thresholds.getInt("extreme-armor-swaps", 6);
        antiBreakDurability = thresholds.getInt("anti-break-durability", 11);
        antiBreakPatternThreshold = thresholds.getInt("anti-break-pattern-threshold", 2);
    }

    @Override
    public void onInventoryClickPacket(Player player, PlayerData data, int slot, int button, int windowId,
                                        long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        // Only analyze clicks targeting armor slots (windowId 0 = player inventory)
        if (windowId != 0) return;
        if (!isArmorSlot(slot)) return;

        data.recordArmorClick(timestampMillis);

        // Check for anti-break pattern: examine what's in the slot being clicked
        checkAntiBreakPattern(player, data, slot);

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Armor manipulation during active combat
        boolean inCombat = (timestampMillis - data.getLastDamageTakenMillis() <= combatWindowMs);

        if (inCombat) {
            int recentArmorClicks = data.getArmorClicksInWindow(timestampMillis, combatWindowMs);
            if (recentArmorClicks >= 2) {
                evidence += 1.5;
                details.append(String.format(Locale.ROOT, "combatArmorClicks=%d ", recentArmorClicks));
            }
        }

        // Signal 2: Rapid armor swapping
        int armorClicks = data.getArmorClicksInWindow(timestampMillis, armorSwapWindowMs);
        if (armorClicks >= extremeArmorSwaps) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "extremeArmorSwaps=%d/%dms ", armorClicks, armorSwapWindowMs));
        } else if (armorClicks >= suspiciousArmorSwaps) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "rapidArmorSwaps=%d/%dms ", armorClicks, armorSwapWindowMs));
        }

        // Signal 3: Anti-break pattern accumulation
        int antiBreak = data.getArmorAntiBreakPatterns();
        if (antiBreak >= antiBreakPatternThreshold) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "antiBreak=%d ", antiBreak));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "slot=%d inCombat=%b", slot, inCombat));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    private boolean isArmorSlot(int slot) {
        return slot >= ARMOR_SLOT_MIN && slot <= ARMOR_SLOT_MAX;
    }

    /**
     * Detects the anti-break pattern: armor being removed at very low durability.
     * AutoArmor modules typically un-equip armor at exactly 10 durability to preserve it.
     */
    private void checkAntiBreakPattern(Player player, PlayerData data, int slot) {
        PlayerInventory inv = player.getInventory();
        ItemStack item = null;

        // Map ClickWindow slot to PlayerInventory armor slot
        switch (slot) {
            case 5 -> item = inv.getHelmet();
            case 6 -> item = inv.getChestplate();
            case 7 -> item = inv.getLeggings();
            case 8 -> item = inv.getBoots();
        }

        if (item == null || item.getType() == Material.AIR) return;
        if (!item.getType().isItem()) return;

        int maxDurability = item.getType().getMaxDurability();
        if (maxDurability <= 0) return;

        @SuppressWarnings("deprecation")
        int remainingDurability = maxDurability - item.getDurability();
        if (remainingDurability > 0 && remainingDurability <= antiBreakDurability) {
            data.recordArmorAntiBreakPattern();
        }
    }
}
