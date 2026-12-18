package dev.vectorguard.hook;

import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;

/** Resolves VectorGuard placeholder names; kept apart from PlaceholderAPI so it loads without it. */
public final class PlaceholderValues {
    private PlaceholderValues() {
    }

    /**
     * @param params    the part after {@code vectorguard_}
     * @param vlOfCheck VL for a check id, or null for an unknown check
     * @return the value, or null for an unknown placeholder
     */
    public static String resolve(String params, Supplier<Double> threat, Supplier<Double> totalVl,
                                 Function<String, Double> vlOfCheck) {
        String key = params.toLowerCase(Locale.ROOT);
        if (key.equals("threat")) {
            return String.format(Locale.ROOT, "%.0f", threat.get());
        }
        if (key.equals("total_vl")) {
            return format(totalVl.get());
        }
        if (key.startsWith("vl_")) {
            Double vl = vlOfCheck.apply(key.substring(3));
            return vl == null ? null : format(vl);
        }
        return null;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
