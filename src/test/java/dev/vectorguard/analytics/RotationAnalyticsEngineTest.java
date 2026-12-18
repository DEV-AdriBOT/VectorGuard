package dev.vectorguard.analytics;

import dev.vectorguard.analytics.model.RotationWindowMetrics;
import dev.vectorguard.data.model.RotationSample;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RotationAnalyticsEngineTest {
    private RotationAnalyticsEngine engine;

    @BeforeEach
    void setUp() {
        engine = new RotationAnalyticsEngine();
    }

    @Test
    void analyze_emptySamples_returnsZeroes() {
        RotationWindowMetrics metrics = engine.analyze(Collections.emptyList());
        assertEquals(0, metrics.sampleCount());
        assertEquals(0.0, metrics.meanAbsYawDelta());
        assertEquals(0.0, metrics.yawDeltaStdDev());
    }

    @Test
    void analyze_singleSample() {
        RotationSample sample = new RotationSample(
            1000L, 1L, 10.0F, 5.0F,
            10.0F, 5.0F, 0.0F, 0.0F
        );
        RotationWindowMetrics metrics = engine.analyze(List.of(sample));
        assertEquals(1, metrics.sampleCount());
        assertEquals(10.0, metrics.meanAbsYawDelta(), 1.0E-5);
        assertEquals(5.0, metrics.meanAbsPitchDelta(), 1.0E-5);
        assertEquals(0.0, metrics.yawDeltaStdDev(), 1.0E-5);
        assertEquals(10.0, metrics.maxAbsYawDelta(), 1.0E-5);
    }

    @Test
    void analyze_multipleSamples_computesMeanCorrectly() {
        List<RotationSample> samples = List.of(
            new RotationSample(1000L, 1L, 0, 0, 2.0F, 1.0F, 0, 0),
            new RotationSample(1050L, 2L, 2, 1, 4.0F, 3.0F, 2.0F, 2.0F),
            new RotationSample(1100L, 3L, 6, 4, 6.0F, 5.0F, 2.0F, 2.0F)
        );
        RotationWindowMetrics metrics = engine.analyze(samples);
        assertEquals(3, metrics.sampleCount());
        // Mean abs yaw: (2+4+6)/3 = 4.0
        assertEquals(4.0, metrics.meanAbsYawDelta(), 1.0E-5);
        // Mean abs pitch: (1+3+5)/3 = 3.0
        assertEquals(3.0, metrics.meanAbsPitchDelta(), 1.0E-5);
        assertEquals(6.0, metrics.maxAbsYawDelta(), 1.0E-5);
    }

    @Test
    void analyze_zeroDeltas_zeroStdDev() {
        List<RotationSample> samples = List.of(
            new RotationSample(1000L, 1L, 0, 0, 3.0F, 2.0F, 0, 0),
            new RotationSample(1050L, 2L, 3, 2, 3.0F, 2.0F, 0, 0),
            new RotationSample(1100L, 3L, 6, 4, 3.0F, 2.0F, 0, 0)
        );
        RotationWindowMetrics metrics = engine.analyze(samples);
        assertEquals(0.0, metrics.yawDeltaStdDev(), 1.0E-9);
        assertEquals(0.0, metrics.pitchDeltaStdDev(), 1.0E-9);
    }

    @Test
    void analyze_maxAcceleration_tracked() {
        List<RotationSample> samples = List.of(
            new RotationSample(1000L, 1L, 0, 0, 1.0F, 0, 0, 0),
            new RotationSample(1050L, 2L, 1, 0, 2.0F, 0, 5.0F, 0),
            new RotationSample(1100L, 3L, 3, 0, 3.0F, 0, 1.0F, 0)
        );
        RotationWindowMetrics metrics = engine.analyze(samples);
        assertEquals(5.0, metrics.maxAbsYawAcceleration(), 1.0E-5);
    }

    @Test
    void analyze_lastAbsYawDelta_isLastSample() {
        List<RotationSample> samples = List.of(
            new RotationSample(1000L, 1L, 0, 0, 10.0F, 0, 0, 0),
            new RotationSample(1050L, 2L, 10, 0, 1.5F, 0, 0, 0)
        );
        RotationWindowMetrics metrics = engine.analyze(samples);
        assertEquals(1.5, metrics.lastAbsYawDelta(), 1.0E-5);
    }

    @Test
    void analyze_negativeDeltasBecomesAbsolute() {
        RotationSample sample = new RotationSample(
            1000L, 1L, 0, 0,
            -7.0F, -3.0F, -2.0F, -1.0F
        );
        RotationWindowMetrics metrics = engine.analyze(List.of(sample));
        assertEquals(7.0, metrics.meanAbsYawDelta(), 1.0E-5);
        assertEquals(3.0, metrics.meanAbsPitchDelta(), 1.0E-5);
        assertEquals(7.0, metrics.maxAbsYawDelta(), 1.0E-5);
        assertEquals(2.0, metrics.maxAbsYawAcceleration(), 1.0E-5);
    }
}
