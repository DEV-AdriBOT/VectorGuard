package dev.vectorguard.util;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatsUtilTest {

    @Test
    void mean_emptyCollection() {
        assertEquals(0.0D, StatsUtil.mean(Collections.emptyList()));
    }

    @Test
    void mean_singleValue() {
        assertEquals(7.0D, StatsUtil.mean(List.of(7.0D)), 1.0E-12D);
    }

    @Test
    void mean_multipleValues() {
        assertEquals(3.0D, StatsUtil.mean(List.of(1.0D, 2.0D, 3.0D, 4.0D, 5.0D)), 1.0E-12D);
    }

    @Test
    void stddev_emptyCollection() {
        assertEquals(0.0D, StatsUtil.stddev(Collections.emptyList(), 0.0D));
    }

    @Test
    void stddev_singleValue() {
        assertEquals(0.0D, StatsUtil.stddev(List.of(10.0D), 10.0D));
    }

    @Test
    void stddev_uniformValues() {
        List<Double> values = List.of(5.0D, 5.0D, 5.0D);
        assertEquals(0.0D, StatsUtil.stddev(values, 5.0D), 1.0E-12D);
    }

    @Test
    void stddev_knownValues() {
        // Population stddev of [2, 4, 4, 4, 5, 5, 7, 9] = 2.0
        List<Double> values = List.of(2.0D, 4.0D, 4.0D, 4.0D, 5.0D, 5.0D, 7.0D, 9.0D);
        double mean = StatsUtil.mean(values);
        assertEquals(5.0D, mean, 1.0E-12D);
        assertEquals(2.0D, StatsUtil.stddev(values, mean), 1.0E-12D);
    }

    @Test
    void percentile_emptyCollection() {
        assertEquals(0.0D, StatsUtil.percentile(Collections.emptyList(), 50));
    }

    @Test
    void percentile_singleValue() {
        assertEquals(42.0D, StatsUtil.percentile(List.of(42.0D), 50), 1.0E-12D);
    }

    @Test
    void percentile_median() {
        // Sorted: [1, 2, 3, 4, 5]
        // rank = 50/100 * 4 = 2.0 → value at index 2 = 3.0
        List<Double> values = List.of(5.0D, 1.0D, 3.0D, 2.0D, 4.0D);
        assertEquals(3.0D, StatsUtil.percentile(values, 50), 1.0E-12D);
    }

    @Test
    void percentile_interpolation() {
        // Sorted: [10, 20, 30, 40]
        // 25th = rank 0.25*(3)=0.75 → lerp(10, 20, 0.75) = 17.5
        List<Double> values = List.of(10.0D, 20.0D, 30.0D, 40.0D);
        assertEquals(17.5D, StatsUtil.percentile(values, 25), 1.0E-12D);
    }

    @Test
    void percentile_p0_returnsMin() {
        List<Double> values = List.of(1.0D, 5.0D, 10.0D);
        assertEquals(1.0D, StatsUtil.percentile(values, 0), 1.0E-12D);
    }

    @Test
    void percentile_p100_returnsMax() {
        List<Double> values = List.of(1.0D, 5.0D, 10.0D);
        assertEquals(10.0D, StatsUtil.percentile(values, 100), 1.0E-12D);
    }
}
