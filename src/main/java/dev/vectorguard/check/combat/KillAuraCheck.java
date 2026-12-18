package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Locale;

/**
 * Detects KillAura-style combat automation.
 *
 * KillAura modules attack entities the player is NOT looking at,
 * attack multiple entities in a single tick, and produce perfect
 * attack timing at full cooldown with zero variance.
 *
 * Detection based on analysis of:
 * - Meteor Client KillAura.java (multi-target, rotation mismatch, perfect cooldown)
 * - MeteorPlus KillAuraPlus/Matrix mode (GCD rotation correction, smooth aimbotting)
 * - Meteorist ZKillaura.java (crosshair-gated but with crit timing patterns)
 *
 * Signals:
 * 1. Attacking multiple distinct entities in the same tick
 * 2. Attack angle mismatch (attacking entity player isn't looking at)
 * 3. Attacking through walls with no line of sight
 * 4. Perfect cooldown consistency (zero variance in attack timing)
 */
public final class KillAuraCheck extends Check {

    private int sessionMinTicks = 60;
    private double maxAngleMismatch = 45.0;
    private int multiEntityWindowTicks = 20;
    private int multiEntityThreshold = 3;
    private int pingCutoffMs = 300;

    public KillAuraCheck(VectorGuardPlugin plugin) {
        super(plugin, "killaura", "KillAura", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 60);
        maxAngleMismatch = thresholds.getDouble("max-angle-mismatch", 45.0);
        multiEntityWindowTicks = thresholds.getInt("multi-entity-window-ticks", 20);
        multiEntityThreshold = thresholds.getInt("multi-entity-threshold", 3);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 300);
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (isLatencyUnsafe(player, data, pingCutoffMs)) return;
        if (data.getTotalAttacks() < 5) return;

        // Recently took damage — skip to reduce false positives from PvP chaos
        if (timestampMillis - data.getLastDamageTakenMillis() < 300) return;

        data.recordAttackEntityThisTick(tick, victim.getEntityId());

        double evidence = 0.0;
        StringBuilder details = new StringBuilder();

        // Signal 1: Multi-entity attacks in same tick
        int entitiesThisTick = data.getDistinctEntitiesAttackedInTick(tick);
        if (entitiesThisTick > 1) {
            evidence += 2.5;
            details.append(String.format(Locale.ROOT, "multiTarget=%d ", entitiesThisTick));
        }

        // Signal 2: Frequent multi-entity attack ticks
        int multiTicks = data.countMultiEntityAttackTicks(tick, multiEntityWindowTicks);
        if (multiTicks >= multiEntityThreshold) {
            evidence += 1.5;
            details.append(String.format(Locale.ROOT, "multiTicks=%d ", multiTicks));
        }

        // Signal 3: Attack angle mismatch — player's look direction vs entity position
        if (victim instanceof LivingEntity) {
            double angleMismatch = computeAngleMismatch(player, victim);
            if (angleMismatch > maxAngleMismatch) {
                evidence += 1.5;
                details.append(String.format(Locale.ROOT, "angleMismatch=%.1f° ", angleMismatch));
            }
        }

        // Signal 4: Line of sight check — attacking through walls
        if (victim instanceof LivingEntity livingVictim) {
            if (!player.hasLineOfSight(livingVictim)) {
                evidence += 2.0;
                details.append("noLOS ");
            }
        }

        // Signal 5: Perfect cooldown abuse — attacks always at exactly 100% cooldown
        float cooldownProgress = player.getAttackCooldown();
        // getAttackCooldown() returns 0.0-1.0 where 1.0 = full
        // Track if it's always exactly 1.0 (or very close)
        // Only flag if we also see other signals (compound evidence)
        if (cooldownProgress > 0.99 && evidence > 0) {
            evidence += 0.5;
            details.append(String.format(Locale.ROOT, "perfectCD=%.2f ", cooldownProgress));
        }

        if (evidence >= 1.5) {
            fail(player, data, evidence, details.toString().trim());
        }
    }

    /**
     * Computes the angle between the player's look direction and the direction
     * to the attacked entity. A high angle means the player attacked without looking.
     */
    private double computeAngleMismatch(Player player, Entity target) {
        Vector lookDir = player.getLocation().getDirection().normalize();
        // Use eye location for LivingEntity to reduce false positives at close range
        Vector targetPos = (target instanceof LivingEntity le) ? le.getEyeLocation().toVector() : target.getLocation().toVector();
        Vector toTarget = targetPos
            .subtract(player.getEyeLocation().toVector())
            .normalize();

        double dot = lookDir.dot(toTarget);
        dot = Math.max(-1.0, Math.min(1.0, dot));
        return Math.toDegrees(Math.acos(dot));
    }
}
