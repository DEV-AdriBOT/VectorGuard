package dev.vectorguard.check.combat;

/** Pure helpers for judging the direction of a sprinting player's ground movement. */
final class SprintMotion {
    private SprintMotion() {
    }

    /** Angle in degrees between the horizontal movement and the direction the yaw faces. */
    static double angleToLook(double dx, double dz, float yaw) {
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6) {
            return 0.0;
        }
        double radians = Math.toRadians(yaw);
        double lookX = -Math.sin(radians);
        double lookZ = Math.cos(radians);
        double dot = (dx * lookX + dz * lookZ) / length;
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot))));
    }

    /**
     * Counts consecutive judged ground ticks spent moving backwards. Momentum after a turn or a
     * landing fades within a few ground ticks, so only a sustained streak counts.
     */
    static final class Streak {
        private int ticks;

        /** Returns true when the streak reaches {@code required}; the streak then restarts. */
        boolean record(boolean judged, boolean backwards, int required) {
            if (!judged || !backwards) {
                ticks = 0;
                return false;
            }
            if (++ticks < required) {
                return false;
            }
            ticks = 0;
            return true;
        }
    }
}
