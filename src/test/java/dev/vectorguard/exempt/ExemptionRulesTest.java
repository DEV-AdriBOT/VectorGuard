package dev.vectorguard.exempt;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExemptionRulesTest {
    @Test
    void windowsExtendButNeverShorten() {
        long until = ExemptionRules.extend(0L, 1000L, 3000L);
        assertEquals(4000L, until);
        assertEquals(4000L, ExemptionRules.extend(until, 2000L, 1000L));
        assertEquals(6000L, ExemptionRules.extend(until, 3000L, 3000L));
        assertEquals(until, ExemptionRules.extend(until, 3000L, 0L));
    }

    @Test
    void windowExpiresOnItsOwn() {
        assertTrue(ExemptionRules.isActive(4000L, 3999L));
        assertFalse(ExemptionRules.isActive(4000L, 4000L));
    }

    @Test
    void tpsPauseRespectsThresholdAndCanBeDisabled() {
        assertTrue(ExemptionRules.isPausedByTps(15.0, 17.0));
        assertFalse(ExemptionRules.isPausedByTps(19.9, 17.0));
        assertFalse(ExemptionRules.isPausedByTps(5.0, 0.0));
    }

    @Test
    void bypassAppliesGloballyOrPerCheck() {
        assertTrue(ExemptionRules.bypasses(Set.of("vectorguard.bypass")::contains, "reach"));
        assertTrue(ExemptionRules.bypasses(Set.of("vectorguard.bypass.reach")::contains, "reach"));
        assertFalse(ExemptionRules.bypasses(Set.of("vectorguard.bypass.reach")::contains, "timer"));
        assertFalse(ExemptionRules.bypasses(Set.<String>of()::contains, "reach"));
    }

    @Test
    void combatTeleportsAreNotExempted() {
        assertTrue(ExemptionRules.isCombatTeleport("ENDER_PEARL"));
        assertTrue(ExemptionRules.isCombatTeleport("CHORUS_FRUIT"));
        assertFalse(ExemptionRules.isCombatTeleport("COMMAND"));
        assertFalse(ExemptionRules.isCombatTeleport("PLUGIN"));
    }

    @Test
    void settingsMapEachEventToItsWindow() {
        var settings = new ExemptionRules.Settings(true, 1, 2, 3, 4, 5, 17.0);
        assertEquals(1, settings.windowFor(ExemptionRules.Event.JOIN));
        assertEquals(2, settings.windowFor(ExemptionRules.Event.TELEPORT));
        assertEquals(3, settings.windowFor(ExemptionRules.Event.RESPAWN));
        assertEquals(4, settings.windowFor(ExemptionRules.Event.WORLD_CHANGE));
        assertEquals(5, settings.windowFor(ExemptionRules.Event.GAMEMODE_CHANGE));
    }
}
