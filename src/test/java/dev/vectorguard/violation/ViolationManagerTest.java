package dev.vectorguard.violation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ViolationManagerTest {
    private ViolationManager vm;
    private UUID player;

    @BeforeEach
    void setUp() {
        vm = new ViolationManager();
        player = UUID.randomUUID();
    }

    @Test
    void applyEvidence_belowThreshold_noVL() {
        ViolationState state = vm.applyEvidence(player, "test", 0.5, 3.0, 1.0, 1000L);
        assertEquals(0.0, state.getViolationLevel(), 1.0E-12);
        assertEquals(0.5, state.getBuffer(), 1.0E-12);
    }

    @Test
    void applyEvidence_exactThreshold_oneVL() {
        vm.applyEvidence(player, "test", 1.5, 3.0, 1.0, 1000L);
        ViolationState state = vm.applyEvidence(player, "test", 1.5, 3.0, 1.0, 2000L);
        // buffer reaches 3.0, 1 breach: buffer = 0.0, VL = 1.0
        assertEquals(1.0, state.getViolationLevel(), 1.0E-12);
        assertEquals(0.0, state.getBuffer(), 1.0E-12);
    }

    @Test
    void applyEvidence_multipleBreaches() {
        ViolationState state = vm.applyEvidence(player, "test", 7.0, 3.0, 2.0, 1000L);
        // 7.0 / 3.0 = 2 breaches, remainder 1.0, VL = 2*2.0 = 4.0
        assertEquals(4.0, state.getViolationLevel(), 1.0E-12);
        assertEquals(1.0, state.getBuffer(), 1.0E-12);
    }

    @Test
    void decay_reducesBufferAndVL() {
        vm.applyEvidence(player, "test", 5.0, 3.0, 1.0, 1000L);
        // 1 breach: buffer = 2.0, VL = 1.0
        vm.decay(player, "test", 0.5, 0.1);
        ViolationState state = vm.getState(player, "test");
        assertNotNull(state);
        assertEquals(1.5, state.getBuffer(), 1.0E-12);
        assertEquals(0.9, state.getViolationLevel(), 1.0E-12);
    }

    @Test
    void decay_floorsAtZero() {
        vm.applyEvidence(player, "test", 0.1, 3.0, 1.0, 1000L);
        vm.decay(player, "test", 10.0, 10.0);
        ViolationState state = vm.getState(player, "test");
        assertNotNull(state);
        assertEquals(0.0, state.getBuffer(), 1.0E-12);
        assertEquals(0.0, state.getViolationLevel(), 1.0E-12);
    }

    @Test
    void decay_nonExistentPlayer_noop() {
        assertDoesNotThrow(() -> vm.decay(UUID.randomUUID(), "test", 1.0, 1.0));
    }

    @Test
    void getStates_empty() {
        Map<String, ViolationState> states = vm.getStates(UUID.randomUUID());
        assertNotNull(states);
        assertTrue(states.isEmpty());
    }

    @Test
    void getStates_multipleChecks() {
        vm.applyEvidence(player, "check-a", 1.0, 3.0, 1.0, 1000L);
        vm.applyEvidence(player, "check-b", 2.0, 3.0, 1.0, 1000L);
        Map<String, ViolationState> states = vm.getStates(player);
        assertEquals(2, states.size());
        assertTrue(states.containsKey("check-a"));
        assertTrue(states.containsKey("check-b"));
    }

    @Test
    void clear_removesAll() {
        vm.applyEvidence(player, "test", 1.0, 3.0, 1.0, 1000L);
        vm.clear(player);
        assertNull(vm.getState(player, "test"));
        assertTrue(vm.getStates(player).isEmpty());
    }

    @Test
    void lastFlagMillis_recordedCorrectly() {
        vm.applyEvidence(player, "test", 1.0, 3.0, 1.0, 42000L);
        assertEquals(42000L, vm.getState(player, "test").getLastFlagMillis());
    }
}
