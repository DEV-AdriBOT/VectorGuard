package dev.vectorguard.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AngleUtilTest {

    @Test
    void wrapDegreesFloat_noWrap() {
        assertEquals(45.0F, AngleUtil.wrapDegrees(45.0F), 1.0E-5F);
    }

    @Test
    void wrapDegreesFloat_positive360() {
        assertEquals(0.0F, AngleUtil.wrapDegrees(360.0F), 1.0E-5F);
    }

    @Test
    void wrapDegreesFloat_positive540() {
        // 540 % 360 = 180 → >=180 → 180 - 360 = -180
        assertEquals(-180.0F, AngleUtil.wrapDegrees(540.0F), 1.0E-5F);
    }

    @Test
    void wrapDegreesFloat_negative() {
        assertEquals(-90.0F, AngleUtil.wrapDegrees(-90.0F), 1.0E-5F);
    }

    @Test
    void wrapDegreesFloat_largeNegative() {
        float result = AngleUtil.wrapDegrees(-450.0F);
        assertTrue(result >= -180.0F && result < 180.0F,
            "Wrapped value out of range: " + result);
    }

    @Test
    void wrapDegreesDouble_noWrap() {
        assertEquals(90.0D, AngleUtil.wrapDegrees(90.0D), 1.0E-9D);
    }

    @Test
    void wrapDegreesDouble_positive720() {
        assertEquals(0.0D, AngleUtil.wrapDegrees(720.0D), 1.0E-9D);
    }

    @Test
    void wrapDegreesDouble_negativeWrap() {
        double result = AngleUtil.wrapDegrees(-270.0D);
        assertEquals(90.0D, result, 1.0E-9D);
    }

    @Test
    void absWrappedDifference_sameAngle() {
        assertEquals(0.0F, AngleUtil.absWrappedDifference(45.0F, 45.0F), 1.0E-5F);
    }

    @Test
    void absWrappedDifference_smallDelta() {
        assertEquals(10.0F, AngleUtil.absWrappedDifference(170.0F, 180.0F), 1.0E-5F);
    }

    @Test
    void absWrappedDifference_wrapAround() {
        // -170 to 170: raw delta is 340, wrapped should be -20, abs = 20
        assertEquals(20.0F, AngleUtil.absWrappedDifference(-170.0F, 170.0F), 1.0E-5F);
    }

    @Test
    void absWrappedDifference_oppositeSigns() {
        Float diff = AngleUtil.absWrappedDifference(-90.0F, 90.0F);
        assertEquals(180.0F, diff, 1.0E-5F);
    }
}
