package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * Mace Auto-Swap Check.
 *
 * Detects the AttributeSwap exploit (Meteor Client) that automatically
 * switches the player's held item to a Mace when:
 *  - The player starts falling (fallDistance > threshold)
 *  - The player is about to attack
 *  - The Mace has optimal enchantments (Density, Wind Burst, Breach)
 *
 * After the Mace attack, the hack immediately swaps back to the previous
 * weapon. This creates an inhuman swap pattern:
 *   tick N:   holding sword → start falling
 *   tick N+1: swap to Mace (instant, 0-1 tick delay)
 *   tick N+2: attack with Mace
 *   tick N+3: swap back to sword
 *
 * Detection approach:
 *  - Track held item slot changes near Mace attacks
 *  - Flag if the player swaps TO Mace within a very short window before
 *    attack and swaps AWAY immediately after
 *  - Track frequency of "precision swaps" — if every Mace attack is
 *    preceded by a last-moment swap, it's automated
 *
 * Signals:
 *  - rapidSwapAttack:  Mace appeared in hand < N ticks before attack
 *  - swapBack:         Player swapped away from Mace within N ticks after attack
 *  - consistentPattern: High ratio of swap-attack-swap patterns over time
 */
public final class MaceSwapCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 300;
    private double minFallDistanceForCheck = 1.5;
    private int preSwapWindowTicks = 3;
    private int postSwapWindowTicks = 5;
    private int minPatternsForAnalysis = 4;
    private double suspiciousPatternRatio = 0.80;

    // Material check — Mace only exists in 1.21+
    private static final boolean HAS_MACE;
    private static final Material MACE_MATERIAL;

    static {
        Material mat = null;
        boolean found = false;
        try {
            mat = Material.valueOf("MACE");
            found = true;
        } catch (IllegalArgumentException ignored) {
        }
        MACE_MATERIAL = mat;
        HAS_MACE = found;
    }

    public MaceSwapCheck(VectorGuardPlugin plugin) {
        super(plugin, "mace-swap", "MaceSwap", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        minFallDistanceForCheck = thresholds.getDouble("min-fall-distance", 1.5);
        preSwapWindowTicks = thresholds.getInt("pre-swap-window-ticks", 3);
        postSwapWindowTicks = thresholds.getInt("post-swap-window-ticks", 5);
        minPatternsForAnalysis = thresholds.getInt("min-patterns-for-analysis", 4);
        suspiciousPatternRatio = thresholds.getDouble("suspicious-pattern-ratio", 0.80);
    }

    /**
     * When the player attacks with a Mace while falling, check for
     * suspicious slot-change patterns.
     */
    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (!HAS_MACE) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (mainHand.getType() != MACE_MATERIAL) return;

        float fallDistance = player.getFallDistance();
        if (fallDistance < minFallDistanceForCheck) return;

        // Record that the player attacked with a Mace while falling
        data.recordMaceAttackWhileFalling(tick);

        // Check if there was a recent held-item change right before this attack
        long lastSlotChangeTick = data.getLastHeldItemChangeTick();
        boolean recentPreSwap = lastSlotChangeTick > 0
            && (tick - lastSlotChangeTick) <= preSwapWindowTicks;

        if (recentPreSwap) {
            data.recordMacePreSwapPattern();
        }

        // Analyze accumulated patterns
        int totalMaceAttacks = data.getMaceAttacksWhileFalling();
        int preSwapPatterns = data.getMacePreSwapPatterns();

        if (totalMaceAttacks < minPatternsForAnalysis) return;

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // --- Signal 1: Recent pre-swap pattern ---
        if (recentPreSwap) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "rapidSwapAttack(slotDelta=%d) ",
                (int)(tick - lastSlotChangeTick)));
        }

        // --- Signal 2: Consistent swap-attack pattern ratio ---
        double patternRatio = (double) preSwapPatterns / totalMaceAttacks;
        if (patternRatio >= suspiciousPatternRatio && totalMaceAttacks >= minPatternsForAnalysis) {
            evidence += 1.5 + patternRatio;
            details.append(String.format(Locale.ROOT,
                "consistentPattern(attacks=%d,swaps=%d,ratio=%.0f%%) ",
                totalMaceAttacks, preSwapPatterns, patternRatio * 100));
        }

        // --- Signal 3: Verify fall-only Mace usage ---
        // If the player ONLY uses Mace while falling and never while grounded,
        // that could indicate automated weapon selection.
        // (We already filter by fallDistance, so all tracked attacks are during fall)

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "fallDist=%.1f ping=%d",
                fallDistance, player.getPing()));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    /**
     * Post-attack monitoring: check if the player swaps away from Mace
     * very quickly after a Mace fall-attack.
     */
    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        if (!HAS_MACE) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;

        long lastMaceAttackTick = data.getLastMaceAttackWhileFallingTick();
        if (lastMaceAttackTick <= 0) return;

        int ticksSinceAttack = (int)(tick - lastMaceAttackTick);
        if (ticksSinceAttack < 1 || ticksSinceAttack > postSwapWindowTicks) return;

        // Check if player is no longer holding a Mace (swapped away)
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (mainHand.getType() != MACE_MATERIAL) {
            data.recordMacePostSwapPattern();
            data.clearLastMaceAttackWhileFallingTick(); // Only flag once per attack

            int postSwaps = data.getMacePostSwapPatterns();
            int totalAttacks = data.getMaceAttacksWhileFalling();

            if (totalAttacks >= minPatternsForAnalysis) {
                double ratio = (double) postSwaps / totalAttacks;
                if (ratio >= suspiciousPatternRatio) {
                    double evidence = 1.5 + ratio;
                    String details = String.format(Locale.ROOT,
                        "swapBack(postSwaps=%d,attacks=%d,ratio=%.0f%%,ticksAfter=%d) ping=%d",
                        postSwaps, totalAttacks, ratio * 100, ticksSinceAttack, player.getPing());
                    fail(player, data, evidence, details);
                }
            }
        }
    }
}
