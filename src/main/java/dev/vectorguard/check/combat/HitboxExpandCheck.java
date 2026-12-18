package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.data.model.RotationSample;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Detects expanded hitbox hacks (Hitboxes module).
 *
 * Targets:
 *   - Meteor Hitboxes (client-side entity BB expansion)
 *   - Asteroide BlockHitboxesModule
 *
 * Rather than only checking reach distance (already covered by ReachCheck), this check
 * analyzes the LATERAL offset of attacks — how far from the entity's actual hitbox center
 * the player's aim ray passes when they land a hit.
 *
 * Signals:
 *   1. Consistent edge-hitting — attacks landing at extreme edges of the actual hitbox
 *   2. High hit success rate against strafing targets at range
 *   3. Attacks where look vector barely intersects entity BB (grazing hits)
 */
public final class HitboxExpandCheck extends Check {

    private static final double PLAYER_HALF_WIDTH = 0.3;

    private int sessionMinTicks = 100;
    private int pingCutoffMs = 300;
    private double maxAttackDistance = 5.0;
    private double edgeHitThreshold = 0.38;     // blocks from BB center to be "edge"
    private double suspiciousEdgeRate = 0.60;    // 60% of hits at edges
    private double extremeEdgeRate = 0.80;
    private int minHitsForAnalysis = 12;
    private int analysisInterval = 4;

    // Per-player edge hit tracking
    private final Map<UUID, int[]> edgeHitTracking = new HashMap<>(); // [edgeHits, totalHits]

    public HitboxExpandCheck(VectorGuardPlugin plugin) {
        super(plugin, "hitbox-expand", "HitboxExpand", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 100);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
        maxAttackDistance = thresholds.getDouble("max-attack-distance", 5.0);
        edgeHitThreshold = thresholds.getDouble("edge-hit-threshold", 0.38);
        suspiciousEdgeRate = thresholds.getDouble("suspicious-edge-rate", 0.60);
        extremeEdgeRate = thresholds.getDouble("extreme-edge-rate", 0.80);
        minHitsForAnalysis = thresholds.getInt("min-hits-for-analysis", 12);
        analysisInterval = thresholds.getInt("analysis-interval", 4);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;

        if (!(victim instanceof LivingEntity living)) return;

        double distance = player.getLocation().distance(victim.getLocation());
        if (distance > maxAttackDistance || distance < 0.5) return;

        // Compute lateral offset: perpendicular distance from player's aim ray to entity BB center
        RotationSample latestRot = data.getLatestRotation();
        if (latestRot == null) return;

        Vector playerEye = player.getEyeLocation().toVector();
        Vector lookDir = player.getEyeLocation().getDirection();

        BoundingBox entityBB = victim.getBoundingBox();
        Vector entityCenter = entityBB.getCenter();

        // Horizontal only: the box is ~1.8 tall, so measuring in 3D would count any aim away
        // from the vertical center (head, legs) as an "edge" hit on every normal attack.
        double lookLength = Math.hypot(lookDir.getX(), lookDir.getZ());
        if (lookLength < 1.0E-4) return; // Looking straight up or down
        double lookX = lookDir.getX() / lookLength;
        double lookZ = lookDir.getZ() / lookLength;

        double toX = entityCenter.getX() - playerEye.getX();
        double toZ = entityCenter.getZ() - playerEye.getZ();
        if (toX * lookX + toZ * lookZ <= 0) return; // Entity behind player

        double lateralOffset = Math.abs(toX * lookZ - toZ * lookX);

        // Compute the entity's BB half-width (max XZ extent)
        double halfWidth = Math.max(entityBB.getWidthX(), entityBB.getWidthZ()) / 2.0;

        // Normalize lateral offset relative to hitbox width
        double normalizedOffset = halfWidth > 0.01 ? lateralOffset / halfWidth : 0.0;

        // Track edge hits; the threshold is in blocks for a player-sized box and scales with width
        UUID uuid = player.getUniqueId();
        int[] tracking = edgeHitTracking.computeIfAbsent(uuid, k -> new int[2]);
        tracking[1]++; // total

        if (lateralOffset > halfWidth * (edgeHitThreshold / PLAYER_HALF_WIDTH)) {
            tracking[0]++; // edge hit
        }

        // Run analysis periodically
        if (tracking[1] < minHitsForAnalysis) return;
        if (tracking[1] % analysisInterval != 0) return;

        double edgeRate = (double) tracking[0] / tracking[1];

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        if (edgeRate >= extremeEdgeRate) {
            evidence += 2.5;
            details.append(String.format(Locale.ROOT, "extremeEdgeRate=%.1f%%(%d/%d) ",
                edgeRate * 100, tracking[0], tracking[1]));
        } else if (edgeRate >= suspiciousEdgeRate) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "highEdgeRate=%.1f%%(%d/%d) ",
                edgeRate * 100, tracking[0], tracking[1]));
        }

        if (evidence >= 1.5) {
            details.append(String.format(Locale.ROOT, "latOffset=%.3f normOffset=%.3f dist=%.1f",
                lateralOffset, normalizedOffset, distance));
            fail(player, data, evidence, details.toString().trim());
        }
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        edgeHitTracking.remove(uniqueId);
    }
}
