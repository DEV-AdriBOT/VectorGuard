package dev.vectorguard.prevention;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiTargetTest {
    private final UUID player = UUID.randomUUID();

    @Test
    void secondEntityInTheSameTickIsMarked() {
        PreventionManager prevention = new PreventionManager(null);
        prevention.onAttackPacket(player, 10, 1000);
        prevention.onAttackPacket(player, 11, 1003);
        assertTrue(prevention.isMarked(player, 11));
        assertFalse(prevention.isMarked(player, 10));
    }

    @Test
    void attacksInDifferentTicksAreLegitimate() {
        PreventionManager prevention = new PreventionManager(null);
        prevention.onAttackPacket(player, 10, 1000);
        prevention.onClientMovement(player);
        prevention.onAttackPacket(player, 11, 1004);
        assertFalse(prevention.isMarked(player, 11));
    }

    @Test
    void clickingTheSameEntityTwiceIsLegitimate() {
        PreventionManager prevention = new PreventionManager(null);
        prevention.onAttackPacket(player, 10, 1000);
        prevention.onAttackPacket(player, 10, 1002);
        assertFalse(prevention.isMarked(player, 10));
    }

    @Test
    void idleTicksApartAreLegitimate() {
        PreventionManager prevention = new PreventionManager(null);
        prevention.onAttackPacket(player, 10, 1000);
        // No movement packet (standing still, not turning), but a tick later.
        prevention.onAttackPacket(player, 11, 1050);
        assertFalse(prevention.isMarked(player, 11));
    }
}
