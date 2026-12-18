package dev.vectorguard.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public final class StatsUtil {
    private StatsUtil() {
    }

    public static double mean(Collection<Double> values) {
        if (values.isEmpty()) {
            return 0.0D;
        }

        double sum = 0.0D;
        for (double value : values) {
            sum += value;
        }

        return sum / values.size();
    }

    public static double stddev(Collection<Double> values, double mean) {
        if (values.size() <= 1) {
            return 0.0D;
        }

        double varianceSum = 0.0D;
        for (double value : values) {
            double delta = value - mean;
            varianceSum += delta * delta;
        }

        return Math.sqrt(varianceSum / values.size());
    }

    public static double percentile(Collection<Double> values, double percentile) {
        if (values.isEmpty()) {
            return 0.0D;
        }

        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);

        double rank = (percentile / 100.0D) * (sorted.size() - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);

        if (low == high) {
            return sorted.get(low);
        }

        double weight = rank - low;
        return sorted.get(low) * (1.0D - weight) + sorted.get(high) * weight;
    }
}
