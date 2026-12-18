package dev.vectorguard.notification;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertPreferenceTest {
    @Test
    void defaultReceivesEverything() {
        assertTrue(AlertPreferences.Preference.DEFAULT.receives(0.1));
    }

    @Test
    void minimumVlFiltersLowerAlerts() {
        var preference = new AlertPreferences.Preference(false, 5.0);
        assertFalse(preference.receives(4.99));
        assertTrue(preference.receives(5.0));
    }

    @Test
    void mutedReceivesNothing() {
        assertFalse(new AlertPreferences.Preference(true, 0.0).receives(100.0));
    }
}
