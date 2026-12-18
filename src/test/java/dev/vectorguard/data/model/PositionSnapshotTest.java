package dev.vectorguard.data.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PositionSnapshotTest {

    @Test
    void recordFields() {
        PositionSnapshot snap = new PositionSnapshot(
            42L, 1000L, 1.0, 2.0, 3.0, 45.0F, -10.0F, true, false
        );
        assertEquals(42L, snap.tick());
        assertEquals(1000L, snap.timestampMillis());
        assertEquals(1.0, snap.x());
        assertEquals(2.0, snap.y());
        assertEquals(3.0, snap.z());
        assertEquals(45.0F, snap.yaw());
        assertEquals(-10.0F, snap.pitch());
        assertTrue(snap.onGround());
        assertFalse(snap.sprinting());
    }

    @Test
    void equality() {
        PositionSnapshot a = new PositionSnapshot(1L, 100L, 0, 64, 0, 0, 0, true, false);
        PositionSnapshot b = new PositionSnapshot(1L, 100L, 0, 64, 0, 0, 0, true, false);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    void inequality() {
        PositionSnapshot a = new PositionSnapshot(1L, 100L, 0, 64, 0, 0, 0, true, false);
        PositionSnapshot b = new PositionSnapshot(2L, 200L, 0, 64, 0, 0, 0, true, false);
        assertNotEquals(a, b);
    }
}
