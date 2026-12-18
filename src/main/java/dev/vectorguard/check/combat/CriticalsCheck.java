package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Locale;

/**
 * Detects fake critical hits via spoofed position packets.
 *
 * Cheaters send fake position packets with small Y offsets right before attacking
 * to trick the server into thinking they're falling (critical hit condition).
 *
 * Detection based on analysis of:
 * - Meteor Client Criticals.java (Packet mode: Y+0.0625, Bypass mode: Y+0.11)
 * - MeteorPlus CriticalsPlus.java (smart crit that varies rate)
 *
 * Signals:
 * 1. Abnormally high critical hit rate (legit players: ~10-30%, cheaters: 80-100%)
 * 2. Position Y oscillation patterns right before attacks (ground→air→ground in 1-2 ticks)
 * 3. onGround flag flipping around attack timing
 */
public final class CriticalsCheck extends Check {

    private int sessionMinTicks = 60;
    private int minHitsForAnalysis = 8;
    private double suspiciousCritRate = 0.75;
    private double extremeCritRate = 0.95;
    private int groundFlipWindowTicks = 3;
    private int pingCutoffMs = 300;

    public CriticalsCheck(VectorGuardPlugin plugin) {
        super(plugin, "criticals", "Criticals", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        minHitsForAnalysis = thresholds.getInt("min-hits-for-analysis", 8);
        suspiciousCritRate = thresholds.getDouble("suspicious-crit-rate", 0.75);
        extremeCritRate = thresholds.getDouble("extreme-crit-rate", 0.95);
        groundFlipWindowTicks = thresholds.getInt("ground-flip-window-ticks", 3);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        // Determine if this hit was a critical
        // Critical conditions: falling (not on ground), not in water, not climbing, not blind, not sprinting
        boolean isCritical = determineCritical(player);

        if (isCritical) {
            data.recordCriticalHit();
        } else {
            data.recordNormalHit();
        }

        int totalHits = data.getTotalHits();
        if (totalHits < minHitsForAnalysis) return;

        double critRate = data.getCriticalRate();
        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Abnormally high crit rate
        if (critRate >= extremeCritRate) {
            evidence += 2.0;
            details.append(String.format(Locale.ROOT, "extremeCritRate=%.1f%% ", critRate * 100));
        } else if (critRate >= suspiciousCritRate) {
            evidence += 1.0;
            details.append(String.format(Locale.ROOT, "highCritRate=%.1f%% ", critRate * 100));
        }

        // Signal 2: Ground flag oscillation around attack
        if (isCritical) {
            boolean groundFlip = detectGroundFlip(data, tick);
            if (groundFlip) {
                evidence += 1.5;
                details.append("groundFlip ");
            }

            // Signal 3: Suspicious small Y offset (Packet-mode criticals use ~0.0625)
            boolean tinyYOffset = detectTinyYOffset(data, tick);
            if (tinyYOffset) {
                evidence += 1.0;
                details.append("tinyYOffset ");
            }
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "hits=%d rate=%.1f%%", totalHits, critRate * 100));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    private boolean determineCritical(Player player) {
        // Vanilla critical conditions: falling, on ground false, not in liquid,
        // not climbing, not blind, not sprinting, not in vehicle
        return !player.isOnGround()
            && player.getFallDistance() > 0.0F
            && !player.isInWater()
            && !player.isClimbing()
            && !player.isSprinting()
            && !player.hasPotionEffect(PotionEffectType.BLINDNESS)
            && player.getVehicle() == null;
    }

    /**
     * Detects if onGround flag flipped from true→false→true within a few ticks around this attack.
     * Packet-mode criticals produce this pattern.
     */
    private boolean detectGroundFlip(PlayerData data, long tick) {
        List<PositionSnapshot> history = data.getPositionHistory();
        if (history.size() < 4) return false;

        int start = Math.max(0, history.size() - groundFlipWindowTicks - 2);
        boolean sawGround = false;
        boolean sawAir = false;
        boolean sawGroundAgain = false;

        for (int i = start; i < history.size(); i++) {
            PositionSnapshot snap = history.get(i);
            if (Math.abs(snap.tick() - tick) > groundFlipWindowTicks) continue;

            if (!sawAir) {
                if (snap.onGround()) {
                    sawGround = true;
                } else if (sawGround) {
                    sawAir = true;
                }
            } else if (snap.onGround()) {
                sawGroundAgain = true;
            }
        }

        return sawGround && sawAir && sawGroundAgain;
    }

    /**
     * Detects suspiciously small Y offsets (characteristic of Packet-mode criticals).
     * Packet mode uses Y+0.0625 then Y+0. Bypass mode uses Y+0.11.
     */
    private boolean detectTinyYOffset(PlayerData data, long tick) {
        List<PositionSnapshot> history = data.getPositionHistory();
        if (history.size() < 3) return false;

        for (int i = Math.max(0, history.size() - 4); i < history.size() - 1; i++) {
            PositionSnapshot a = history.get(i);
            PositionSnapshot b = history.get(i + 1);

            if (Math.abs(a.tick() - tick) > 3) continue;

            double yDelta = Math.abs(b.y() - a.y());
            // Criticals Packet mode uses exactly 0.0625; Bypass uses 0.11
            // Packet-mode criticals: ground→air transition with tiny Y offset
            if (yDelta > 0.01 && yDelta < 0.15 && a.onGround() && !b.onGround()) {
                return true;
            }
        }
        return false;
    }
}
