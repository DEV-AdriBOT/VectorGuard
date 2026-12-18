package dev.vectorguard.analytics;

import dev.vectorguard.analytics.model.AimError;
import dev.vectorguard.analytics.model.RotationWindowMetrics;
import dev.vectorguard.data.model.RotationSample;
import dev.vectorguard.util.AngleUtil;
import dev.vectorguard.util.StatsUtil;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public final class RotationAnalyticsEngine {
    public RotationWindowMetrics analyze(List<RotationSample> samples) {
        if (samples.isEmpty()) {
            return new RotationWindowMetrics(0, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        }

        List<Double> yawDeltas = new ArrayList<>();
        List<Double> pitchDeltas = new ArrayList<>();

        double maxAbsYawDelta = 0.0D;
        double maxAbsYawAcceleration = 0.0D;
        double lastAbsYawDelta = 0.0D;

        for (RotationSample sample : samples) {
            double absYawDelta = Math.abs(sample.deltaYaw());
            double absPitchDelta = Math.abs(sample.deltaPitch());
            yawDeltas.add(absYawDelta);
            pitchDeltas.add(absPitchDelta);

            if (absYawDelta > maxAbsYawDelta) {
                maxAbsYawDelta = absYawDelta;
            }

            double absYawAcceleration = Math.abs(sample.yawAcceleration());
            if (absYawAcceleration > maxAbsYawAcceleration) {
                maxAbsYawAcceleration = absYawAcceleration;
            }

            lastAbsYawDelta = absYawDelta;
        }

        double meanAbsYaw = StatsUtil.mean(yawDeltas);
        double meanAbsPitch = StatsUtil.mean(pitchDeltas);

        return new RotationWindowMetrics(
            samples.size(),
            meanAbsYaw,
            StatsUtil.stddev(yawDeltas, meanAbsYaw),
            maxAbsYawDelta,
            maxAbsYawAcceleration,
            lastAbsYawDelta,
            meanAbsPitch,
            StatsUtil.stddev(pitchDeltas, meanAbsPitch)
        );
    }

    public AimError computeAimError(Player attacker, Entity target) {
        Location eye = attacker.getEyeLocation();
        Vector eyeVec = eye.toVector();

        BoundingBox box = target.getBoundingBox();
        double x = clamp(eyeVec.getX(), box.getMinX(), box.getMaxX());
        double y = clamp(eyeVec.getY(), box.getMinY(), box.getMaxY());
        double z = clamp(eyeVec.getZ(), box.getMinZ(), box.getMaxZ());

        Vector closest = new Vector(x, y, z);
        Vector delta = closest.clone().subtract(eyeVec);

        double horizontal = Math.sqrt(delta.getX() * delta.getX() + delta.getZ() * delta.getZ());
        if (horizontal < 1.0E-6) {
            return new AimError(0.0D, 0.0D, 0.0D);
        }

        double targetYaw = Math.toDegrees(Math.atan2(-delta.getX(), delta.getZ()));
        double targetPitch = Math.toDegrees(-Math.atan2(delta.getY(), horizontal));

        double yawError = Math.abs(AngleUtil.wrapDegrees(targetYaw - eye.getYaw()));
        double pitchError = Math.abs(AngleUtil.wrapDegrees(targetPitch - eye.getPitch()));
        double totalError = Math.hypot(yawError, pitchError);

        return new AimError(yawError, pitchError, totalError);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
