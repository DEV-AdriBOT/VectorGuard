package dev.vectorguard.check.combat;

/**
 * Lower bounds for how far a vanilla client must travel after knockback.
 *
 * Horizontal travel assumes ground friction (the slowest case) and the player pushing
 * against the knockback with full input every tick. Vertical rise uses vanilla gravity and drag.
 */
final class KnockbackModel {
    static final double GROUND_FRICTION = 0.6 * 0.91;
    static final double GRAVITY = 0.08;
    static final double VERTICAL_DRAG = 0.98;

    private KnockbackModel() {
    }

    static double minHorizontalTravel(double kbHorizontal, int ticks, double maxOpposingAccel) {
        double velocity = kbHorizontal;
        double travelled = 0.0;
        for (int i = 0; i < ticks; i++) {
            velocity -= maxOpposingAccel;
            if (velocity <= 0.0) {
                break;
            }
            travelled += velocity;
            velocity *= GROUND_FRICTION;
        }
        return travelled;
    }

    static double minRise(double kbY, int ticks) {
        double velocity = kbY;
        double rise = 0.0;
        for (int i = 0; i < ticks && velocity > 0.0; i++) {
            rise += velocity;
            velocity = (velocity - GRAVITY) * VERTICAL_DRAG;
        }
        return rise;
    }

    /**
     * Outcome for one knockback. An axis is only judged when its expected travel is at least
     * {@code minExpected} and nothing blocks it; a ratio of -1 means the axis was not judged.
     */
    record Verdict(boolean judged, boolean flag, double expectedHorizontal, double expectedRise,
                   double horizontalRatio, double verticalRatio) {
        double worstRatio() {
            if (horizontalRatio < 0) return verticalRatio;
            if (verticalRatio < 0) return horizontalRatio;
            return Math.min(horizontalRatio, verticalRatio);
        }
    }

    static Verdict judge(double kbHorizontal, double kbY, double travelled, double rise, int ticks,
                         boolean horizontalBlocked, boolean verticalBlocked,
                         double maxOpposingAccel, double minExpected, double minRatio) {
        if (ticks <= 0) {
            return new Verdict(false, false, 0.0, 0.0, -1.0, -1.0);
        }

        double expectedHorizontal = minHorizontalTravel(kbHorizontal, ticks, maxOpposingAccel);
        double expectedRise = minRise(kbY, ticks);

        double horizontalRatio = -1.0;
        if (!horizontalBlocked && expectedHorizontal >= minExpected) {
            horizontalRatio = Math.max(0.0, travelled) / expectedHorizontal;
        }

        double verticalRatio = -1.0;
        if (!verticalBlocked && expectedRise >= minExpected) {
            verticalRatio = Math.max(0.0, rise) / expectedRise;
        }

        boolean judged = horizontalRatio >= 0 || verticalRatio >= 0;
        boolean flag = (horizontalRatio >= 0 && horizontalRatio < minRatio)
            || (verticalRatio >= 0 && verticalRatio < minRatio);
        return new Verdict(judged, flag, expectedHorizontal, expectedRise, horizontalRatio, verticalRatio);
    }
}
