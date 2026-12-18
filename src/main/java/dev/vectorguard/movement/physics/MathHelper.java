package dev.vectorguard.movement.physics;

/**
 * The client's trigonometry. Minecraft reads sine and cosine from a 65536-entry table instead of
 * calling {@link Math#sin}, and the way the table index is computed changed between versions
 * (float multiply and int cast, or double multiply and long cast). Both give slightly different
 * answers for some yaws, so the engine can use either and learns which one a client uses.
 */
public final class MathHelper {
    public static final float DEG_TO_RAD = (float) Math.PI / 180.0F;

    private static final float[] SIN = new float[65536];

    static {
        for (int i = 0; i < SIN.length; i++) {
            SIN[i] = (float) Math.sin((double) i * Math.PI * 2.0D / 65536.0D);
        }
    }

    private MathHelper() {
    }

    public static float sin(boolean doubleIndex, float radians) {
        if (doubleIndex) {
            return SIN[(int) ((long) ((double) radians * 10430.378350470453D) & 65535L)];
        }
        return SIN[(int) (radians * 10430.378F) & 65535];
    }

    public static float cos(boolean doubleIndex, float radians) {
        if (doubleIndex) {
            return SIN[(int) ((long) ((double) radians * 10430.378350470453D + 16384.0D) & 65535L)];
        }
        return SIN[(int) (radians * 10430.378F + 16384.0F) & 65535];
    }

    /** Minecraft's Mth.equal, used to decide whether a horizontal axis collided. */
    public static boolean equal(double a, double b) {
        return Math.abs(b - a) < 1.0E-5F;
    }

    public static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }
}
