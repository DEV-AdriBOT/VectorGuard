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
 * Mace NoFall Check.
 *
 * Detects the NoFall + Mace combo exploit where players:
 *  1. Use NoFall to spoof onGround=true in position packets, preventing fall damage
 *  2. While still accumulating/spoofing fall distance for Mace bonus damage
 *
 * The Meteor Client NoFall module has a dedicated "pause-on-mace" setting that
 * pauses NoFall while holding a Mace so fall distance accumulates, but the base
 * exploit still prevents fall damage by spoofing onGround before landing.
 *
 * Detection approach:
 *  - Track Mace attacks that dealt fall-bonus damage (fallDistance > 1.5)
 *  - After the attack, monitor if the player takes fall damage on landing
 *  - If a player consistently deals Mace fall-bonus damage but never takes
 *    fall damage, flag them
 *  - Also detect onGround spoofing: Y velocity is negative (falling) but
 *    onGround flag is true in position packets
 *
 * Signals:
 *  - noFallAfterMace:    Player dealt Mace fall-bonus damage N times but
 *                        took fall damage 0 times
 *  - groundFlagSpoof:    onGround=true while Y is decreasing (clientside
 *                        NoFall packet manipulation)
 *  - fallDamageEvaded:   Large fall distance expected fall damage but none
 *                        received within the landing window
 */
public final class MaceNoFallCheck extends Check {

    private int sessionMinTicks = 60;
    private int pingCutoffMs = 300;
    private double minFallDistanceForTracking = 3.0;
    private int landingWindowTicks = 15;
    private int minFallAttacksForAnalysis = 3;
    private double suspiciousNoFallRatio = 0.8;
    private int groundSpoofWindowTicks = 6;
    private double groundSpoofMinYDrop = 1.5;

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

    public MaceNoFallCheck(VectorGuardPlugin plugin) {
        super(plugin, "mace-nofall", "MaceNoFall", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        minFallDistanceForTracking = thresholds.getDouble("min-fall-distance", 3.0);
        landingWindowTicks = thresholds.getInt("landing-window-ticks", 15);
        minFallAttacksForAnalysis = thresholds.getInt("min-fall-attacks-for-analysis", 3);
        suspiciousNoFallRatio = thresholds.getDouble("suspicious-nofall-ratio", 0.8);
        groundSpoofWindowTicks = thresholds.getInt("ground-spoof-window-ticks", 6);
        groundSpoofMinYDrop = thresholds.getDouble("ground-spoof-min-y-drop", 1.5);
    }

    /**
     * When the player attacks with a Mace while having fall distance,
     * record it and start monitoring for fall damage on landing.
     */
    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (!HAS_MACE) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (mainHand.getType() != MACE_MATERIAL) return;

        float fallDistance = player.getFallDistance();
        if (fallDistance < minFallDistanceForTracking) return;

        // Record that a Mace fall-bonus attack happened
        data.recordMaceFallAttack(tick, fallDistance);
    }

    /**
     * Each tick, check for:
     * 1. Landing events where fall damage should have been taken
     * 2. onGround flag spoofing while falling
     * 3. Accumulated Mace fall-attack vs fall-damage ratio
     */
    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        if (!HAS_MACE) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        List<PositionSnapshot> history = data.getPositionHistory();
        if (history.size() < 4) return;

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // --- Signal 1: onGround spoofing detection ---
        // If the player's Y is decreasing (they are falling) but their
        // onGround flag is true, they are likely using NoFall.
        boolean groundSpoof = detectGroundSpoof(history, tick);
        if (groundSpoof) {
            // Only flag near Mace activity to avoid false positives from
            // other legitimate situations
            ItemStack mainHand = player.getInventory().getItemInMainHand();
            if (mainHand.getType() == MACE_MATERIAL && player.getFallDistance() > 0.5) {
                evidence += 1.5;
                details.append("groundFlagSpoof ");
            }
        }

        // --- Signal 2: Landing without fall damage ---
        // Check if the player just landed (transition from air to ground)
        // after a Mace fall-bonus attack
        if (history.size() >= 2) {
            PositionSnapshot prev = history.get(history.size() - 2);
            PositionSnapshot curr = history.get(history.size() - 1);

            // Player just landed (air → ground)
            if (!prev.onGround() && curr.onGround()) {
                long lastMaceFallTick = data.getLastMaceFallAttackTick();
                double lastMaceFallDist = data.getLastMaceFallDistance();

                // Was there a recent Mace fall-bonus attack?
                if (lastMaceFallTick > 0 && tick - lastMaceFallTick <= landingWindowTicks
                    && lastMaceFallDist >= minFallDistanceForTracking) {

                    // Check if the player took fall damage
                    // Fall damage window: within ~500ms after landing
                    long landingTimeMs = System.currentTimeMillis();
                    long lastDamageMs = data.getLastDamageTakenMillis();

                    // If no damage was taken within the landing window, the player
                    // likely used NoFall
                    if (landingTimeMs - lastDamageMs > 500) {
                        data.recordMaceFallNoDamage();

                        // Check accumulated ratio
                        int fallAttacks = data.getMaceFallAttackCount();
                        int noDamageCount = data.getMaceFallNoDamageCount();

                        if (fallAttacks >= minFallAttacksForAnalysis) {
                            double ratio = (double) noDamageCount / fallAttacks;
                            if (ratio >= suspiciousNoFallRatio) {
                                evidence += 2.0 + ratio;
                                details.append(String.format(Locale.ROOT,
                                    "noFallAfterMace(attacks=%d,noDmg=%d,ratio=%.0f%%,lastFall=%.1f) ",
                                    fallAttacks, noDamageCount, ratio * 100, lastMaceFallDist));
                            }
                        }
                    }
                }
            }
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "ping=%d", player.getPing()));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    /**
     * Detects onGround flag spoofing: player's Y is consistently decreasing
     * (indicating they are falling) but their onGround flag is true.
     * This is the packet-level NoFall technique.
     */
    private boolean detectGroundSpoof(List<PositionSnapshot> history, long tick) {
        int start = Math.max(0, history.size() - groundSpoofWindowTicks);
        double totalYDrop = 0.0;
        int groundWhileFallingCount = 0;
        int samplesChecked = 0;

        for (int i = start + 1; i < history.size(); i++) {
            PositionSnapshot prev = history.get(i - 1);
            PositionSnapshot curr = history.get(i);
            if (Math.abs(curr.tick() - tick) > groundSpoofWindowTicks) continue;

            double yDelta = prev.y() - curr.y(); // positive = falling
            samplesChecked++;

            if (yDelta > 0.1) {
                totalYDrop += yDelta;
                if (curr.onGround()) {
                    groundWhileFallingCount++;
                }
            }
        }

        // Must have significant Y drop with onGround flag set
        return totalYDrop >= groundSpoofMinYDrop
            && groundWhileFallingCount >= 2
            && samplesChecked >= 3;
    }
}
