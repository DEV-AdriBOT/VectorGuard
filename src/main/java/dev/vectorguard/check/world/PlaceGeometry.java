package dev.vectorguard.check.world;

/** Geometry behind the block interaction checks. Pure, so it can be tested without a server. */
public final class PlaceGeometry {

    private PlaceGeometry() {
    }

    /**
     * Whether the clicked face of block (bx, by, bz) faces the eye: a face can only be clicked from its
     * outer side. {@code epsilon} absorbs movement the server has not seen yet.
     */
    public static boolean faceVisible(int faceX, int faceY, int faceZ, double eyeX, double eyeY, double eyeZ,
                                      int bx, int by, int bz, double epsilon) {
        if (faceY > 0) return eyeY > by + 1 - epsilon;
        if (faceY < 0) return eyeY < by + epsilon;
        if (faceX > 0) return eyeX > bx + 1 - epsilon;
        if (faceX < 0) return eyeX < bx + epsilon;
        if (faceZ > 0) return eyeZ > bz + 1 - epsilon;
        if (faceZ < 0) return eyeZ < bz + epsilon;
        return true;
    }

    /** Entity.calculateViewVector. */
    public static double[] look(float yaw, float pitch) {
        double pitchRadians = Math.toRadians(pitch);
        double yawRadians = Math.toRadians(-yaw);
        double cosPitch = Math.cos(pitchRadians);
        return new double[] {Math.sin(yawRadians) * cosPitch, -Math.sin(pitchRadians), Math.cos(yawRadians) * cosPitch};
    }

    /** Whether a ray from the eye along the look, up to {@code reach} long, passes through the block's cell grown by {@code grow}. */
    public static boolean rayHitsBlock(double eyeX, double eyeY, double eyeZ, float yaw, float pitch, double reach,
                                       int bx, int by, int bz, double grow) {
        double[] d = look(yaw, pitch);
        double tMin = 0.0D;
        double tMax = reach;
        double[] origin = {eyeX, eyeY, eyeZ};
        double[] min = {bx - grow, by - grow, bz - grow};
        double[] max = {bx + 1 + grow, by + 1 + grow, bz + 1 + grow};
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(d[axis]) < 1.0E-9D) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) {
                    return false;
                }
                continue;
            }
            double t1 = (min[axis] - origin[axis]) / d[axis];
            double t2 = (max[axis] - origin[axis]) / d[axis];
            tMin = Math.max(tMin, Math.min(t1, t2));
            tMax = Math.min(tMax, Math.max(t1, t2));
            if (tMin > tMax) {
                return false;
            }
        }
        return true;
    }

    /** Distance from the eye to the closest point of the block's cell. */
    public static double distanceToBlock(double eyeX, double eyeY, double eyeZ, int bx, int by, int bz) {
        double dx = Math.max(0.0D, Math.max(bx - eyeX, eyeX - (bx + 1)));
        double dy = Math.max(0.0D, Math.max(by - eyeY, eyeY - (by + 1)));
        double dz = Math.max(0.0D, Math.max(bz - eyeZ, eyeZ - (bz + 1)));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** A real cursor lies on the block: every coordinate within [0, 1]. */
    public static boolean cursorValid(float x, float y, float z) {
        return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z)
            && x >= -1.0E-4F && x <= 1.0001F && y >= -1.0E-4F && y <= 1.0001F && z >= -1.0E-4F && z <= 1.0001F;
    }
}
