package dev.vectorguard.hook;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PlaceholderValuesTest {
    private static String resolve(String params) {
        Map<String, Double> vls = Map.of("reach", 3.456, "timer", 0.0);
        return PlaceholderValues.resolve(params, () -> 42.4, () -> 3.456, vls::get);
    }

    @Test
    void resolvesKnownPlaceholders() {
        assertEquals("42", resolve("threat"));
        assertEquals("3.46", resolve("total_vl"));
        assertEquals("3.46", resolve("vl_reach"));
        assertEquals("3.46", resolve("VL_Reach"));
        assertEquals("0.00", resolve("vl_timer"));
    }

    @Test
    void unknownNamesReturnNull() {
        assertNull(resolve("vl_nope"));
        assertNull(resolve("something"));
    }
}
