package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.util.VersionCompat;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * Mace Fall-Distance Spoofing Check.
 *
 * Detects the Criticals-Mace exploit (Meteor Client and derivatives) where
 * the client sends fake position packets to spoof fall distance:
 *   Packet 1: Y = ground
 *   Packet 2: Y = ground + spoofed height (up to 100+ blocks)
 *   Packet 3: Y = ground (back)
 *
 * The server processes these and awards massive Mace bonus damage without
 * the player actually falling. This check validates position history to
 * ensure the fall trajectory was physically legitimate.
 *
 * Signals:
 *  - roundTripY:       Y went up and back down within < N ticks (spoof pattern)
 *  - impossibleYDelta: Y changed more than terminal velocity allows in 1 tick
 *  - phantomFall:      Server fall distance > 0 but position history shows
 *                      no sustained downward movement
 *  - noTimeInAir:      Player has large fall distance but was on ground
 *                      nearly every tick in recent history
 */
public final class MaceSpoofCheck extends Check {

    // Thresholds loaded from config
    private int sessionMinTicks = 60;
    private int pingCutoffMs = 300;
    private double minFallDistanceToCheck = 1.5;
    private double maxLegitYDeltaPerTick = 4.0;
    private int roundTripWindowTicks = 4;
    private double roundTripMinYDelta = 3.0;
    private int minAirTicksForFall = 3;
    private double phantomFallMinDistance = 5.0;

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
            // Server version < 1.21, Mace does not exist
        }
        MACE_MATERIAL = mat;
        HAS_MACE = found;
    }

    public MaceSpoofCheck(VectorGuardPlugin plugin) {
        super(plugin, "mace-spoof", "MaceSpoof", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        minFallDistanceToCheck = thresholds.getDouble("min-fall-distance", 1.5);
        maxLegitYDeltaPerTick = thresholds.getDouble("max-legit-y-delta-per-tick", 4.0);
        roundTripWindowTicks = thresholds.getInt("round-trip-window-ticks", 4);
        roundTripMinYDelta = thresholds.getDouble("round-trip-min-y-delta", 3.0);
        minAirTicksForFall = thresholds.getInt("min-air-ticks-for-fall", 3);
        phantomFallMinDistance = thresholds.getDouble("phantom-fall-min-distance", 5.0);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (!HAS_MACE) return;
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        // Only check when attacking with a Mace
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (mainHand.getType() != MACE_MATERIAL) return;

        float fallDistance = player.getFallDistance();
        if (fallDistance < minFallDistanceToCheck) return;

        // The player is attacking with a Mace and has fall distance — validate the fall
        List<PositionSnapshot> history = data.getPositionHistory();
        if (history.size() < 4) return;

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // --- Signal 1: Round-trip Y pattern ---
        // Look for rapid up-then-down movement within a tiny tick window.
        // Legitimate falls have a smooth, sustained downward trajectory.
        boolean roundTrip = detectRoundTripY(history, tick);
        if (roundTrip) {
            evidence += 2.5;
            details.append("roundTripY ");
        }

        // --- Signal 2: Impossible Y delta per tick ---
        // Vanilla terminal velocity is ~3.92 blocks/tick. Spoofed packets can
        // jump 50-100+ blocks in a single tick.
        double maxYDelta = computeMaxYDeltaPerTick(history, tick);
        if (maxYDelta > maxLegitYDeltaPerTick) {
            double severity = Math.min(3.0, (maxYDelta - maxLegitYDeltaPerTick) / 10.0);
            evidence += 1.5 + severity;
            details.append(String.format(Locale.ROOT, "impossibleYDelta=%.1f ", maxYDelta));
        }

        // --- Signal 3: Phantom fall (fall distance but no sustained air time) ---
        // Legitimate Mace falls mean the player is in the air for several ticks.
        // Spoofed falls happen in 1-3 packets with onGround mostly true.
        if (fallDistance >= phantomFallMinDistance) {
            int airTicks = countRecentAirTicks(history, tick, 10);
            if (airTicks < minAirTicksForFall) {
                evidence += 2.0;
                details.append(String.format(Locale.ROOT, "phantomFall(airTicks=%d,fallDist=%.1f) ",
                    airTicks, fallDistance));
            }
        }

        // --- Signal 4: Y position consistency check ---
        // For a legitimate fall of N blocks, we should see the player's Y decrease
        // by approximately N blocks over time. If fall distance is large but actual
        // max Y difference in history is tiny, the fall was spoofed.
        double actualMaxYDrop = computeMaxYDrop(history, tick, 20);
        if (fallDistance > 5.0 && actualMaxYDrop < fallDistance * 0.3) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "yDropMismatch(drop=%.1f,fall=%.1f) ",
                actualMaxYDrop, fallDistance));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "fallDist=%.1f ping=%d", fallDistance, player.getPing()));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    /**
     * Detects the round-trip Y pattern: Y goes up significantly then comes
     * back down within a very short tick window. This is the signature of the
     * Meteor Client Criticals Mace exploit that sends position packets:
     * ground → high Y → ground.
     */
    private boolean detectRoundTripY(List<PositionSnapshot> history, long tick) {
        int end = history.size() - 1;
        int start = Math.max(0, end - roundTripWindowTicks - 2);

        for (int i = start; i < end - 1; i++) {
            PositionSnapshot a = history.get(i);
            PositionSnapshot b = history.get(i + 1);

            if (Math.abs(a.tick() - tick) > roundTripWindowTicks + 2) continue;

            double upDelta = b.y() - a.y();
            if (upDelta < roundTripMinYDelta) continue;

            // Found an upward jump — look for the return down within the window
            for (int j = i + 2; j <= Math.min(end, i + roundTripWindowTicks); j++) {
                PositionSnapshot c = history.get(j);
                double downDelta = b.y() - c.y();
                if (downDelta > roundTripMinYDelta * 0.8) {
                    return true; // Y went up and came back down rapidly
                }
            }
        }
        return false;
    }

    /**
     * Computes the maximum absolute Y change between any two consecutive
     * position snapshots in the recent window.
     */
    private double computeMaxYDeltaPerTick(List<PositionSnapshot> history, long tick) {
        double maxDelta = 0.0;
        int start = Math.max(0, history.size() - 10);
        for (int i = start + 1; i < history.size(); i++) {
            PositionSnapshot prev = history.get(i - 1);
            PositionSnapshot curr = history.get(i);
            if (Math.abs(curr.tick() - tick) > 10) continue;

            double delta = Math.abs(curr.y() - prev.y());
            if (delta > maxDelta) maxDelta = delta;
        }
        return maxDelta;
    }

    /**
     * Counts how many of the recent ticks had onGround=false (player in the air).
     */
    private int countRecentAirTicks(List<PositionSnapshot> history, long tick, int windowTicks) {
        int airCount = 0;
        for (int i = Math.max(0, history.size() - windowTicks); i < history.size(); i++) {
            PositionSnapshot snap = history.get(i);
            if (Math.abs(snap.tick() - tick) > windowTicks) continue;
            if (!snap.onGround()) airCount++;
        }
        return airCount;
    }

    /**
     * Computes the maximum Y drop (highest Y minus lowest Y) in the recent
     * position history to validate that a real fall occurred.
     */
    private double computeMaxYDrop(List<PositionSnapshot> history, long tick, int windowTicks) {
        double maxY = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;

        for (int i = Math.max(0, history.size() - windowTicks); i < history.size(); i++) {
            PositionSnapshot snap = history.get(i);
            if (Math.abs(snap.tick() - tick) > windowTicks) continue;
            if (snap.y() > maxY) maxY = snap.y();
            if (snap.y() < minY) minY = snap.y();
        }

        return maxY == Double.NEGATIVE_INFINITY ? 0.0 : maxY - minY;
    }
}
