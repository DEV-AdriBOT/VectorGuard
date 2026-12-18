package dev.vectorguard.check.movement;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.PredictionResult;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Flags movement that no legitimate input explains.
 *
 * The movement engine simulates the client's tick for every input the player could have pressed,
 * with lag-compensated knockback, effects and attributes, and reports how far the closest legitimate
 * prediction is from where the client says it went. A vanilla client lands within floating-point
 * noise; speed, fly, step, high jump, air strafe, no-slow, omni-sprint, fast-fall and
 * anti-knockback leave an offset.
 *
 * Evidence grows with the offset (logarithmically), so tiny offsets need to repeat before they add up
 * while blatant ones flag at once. Offsets above {@code instant-setback-offset} are set back on the spot,
 * within the same server tick, so other players never see the illegal position.
 */
public final class PredictionCheck extends Check {
    private static final double NEAR_MISS = 1.0E-5D;

    private double immediateSetbackOffset = 0.03D;
    private double maxEvidence = 4.0D;

    public PredictionCheck(VectorGuardPlugin plugin) {
        super(plugin, "prediction", "Prediction", CheckCategory.MOVEMENT);
    }

    @Override
    public boolean pausesOnLowTps() {
        return false;
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        immediateSetbackOffset = thresholds.getDouble("instant-setback-offset", 0.03D);
        maxEvidence = thresholds.getDouble("max-evidence", 4.0D);
    }

    @Override
    public void onMovement(Player player, PlayerData data, PredictionResult result, long tick) {
        if (!result.failed()) {
            // With /vg debug on, show offsets above float noise that did not flag: the way to confirm on a
            // live server that legitimate movement predicts to ~0.
            if (result.judged() && result.offset() > NEAR_MISS && plugin.getDebugManager().isDebugEnabled(player.getUniqueId())) {
                plugin.getDebugManager().publishDebug(player, getDisplayName(), String.format(Locale.ROOT,
                    "near-miss offset=%.6f tolerance=%.6f input=%s sims=%d %.1fus",
                    result.offset(), result.tolerance(), result.input(), result.simulations(), result.nanos() / 1000.0D));
            }
            return;
        }

        double ratio = result.offset() / Math.max(1.0E-6D, result.tolerance());
        double evidence = Math.max(0.25D, Math.min(maxEvidence, 0.5D + Math.log10(ratio)));
        fail(player, data, evidence, String.format(Locale.ROOT,
            "type=%s offset=%.5f h=%.5f v=%.5f input=%s %s ground=%s/%s",
            result.diagnosis() == null ? "unknown" : result.diagnosis(),
            result.offset(), result.horizontalOffset(), result.verticalOffset(), result.input(), result.trace(),
            result.clientOnGround(), result.predictedOnGround()));

        // Instant setback: corrected in the same server tick, before the server sends the position to other
        // players, so they never see the illegal move.
        if (immediateSetbackOffset > 0.0D && result.offset() >= immediateSetbackOffset && setsBack() && !isAlertOnly()
            && plugin.getPunishmentPipeline().setbacksEnabled() && !plugin.getExemptionManager().isExempt(player, this)) {
            plugin.getMovementManager().setback(player, data.getSetbackLocation());
        }
    }
}
