package dev.vectorguard.data;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrystalTrackingTest {
    @Test
    void onlyPairsTheSameCrystalAndIgnoresDuplicateAttacks() {
        PlayerData data = new PlayerData(UUID.randomUUID(), 20, 20, 20);
        UUID owned = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        data.recordCrystalPlace(owned, 10);
        assertTrue(data.recordCrystalAttack(other, 11));
        assertTrue(data.recordCrystalAttack(owned, 12));
        assertFalse(data.recordCrystalAttack(owned, 13));
        assertEquals(new PlayerData.CrystalWindow(2, 1), data.getCrystalWindow(13, 20, 3));
        assertEquals(new PlayerData.CrystalWindow(2, 0), data.getCrystalWindow(13, 20, 1));
        assertEquals(new PlayerData.CrystalWindow(1, 1), data.getCrystalWindow(31, 20, 3));
        assertEquals(new PlayerData.CrystalWindow(0, 0), data.getCrystalWindow(32, 20, 3));
    }
}
