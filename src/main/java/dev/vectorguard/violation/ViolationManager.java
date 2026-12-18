package dev.vectorguard.violation;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ViolationManager {
    private final Map<UUID, Map<String, ViolationState>> states = new ConcurrentHashMap<>();

    public ViolationState applyEvidence(UUID uniqueId, String checkId, double evidence, double bufferThreshold, double vlPerBreach, long nowMillis) {
        ViolationState state = getOrCreateState(uniqueId, checkId);
        // A zero or negative threshold from config would otherwise overflow the breach count.
        double threshold = Math.max(0.01D, bufferThreshold);

        synchronized (state) {
            state.setLastFlagMillis(nowMillis);
            state.setBuffer(state.getBuffer() + evidence);

            if (state.getBuffer() >= threshold) {
                int breaches = (int) Math.floor(state.getBuffer() / threshold);
                state.setBuffer(state.getBuffer() - (breaches * threshold));
                state.setViolationLevel(state.getViolationLevel() + (breaches * vlPerBreach));
            }
        }

        return state;
    }

    public void decay(UUID uniqueId, String checkId, double bufferDecayPerTick, double vlDecayPerTick) {
        ViolationState state = getState(uniqueId, checkId);
        if (state == null) {
            return;
        }

        synchronized (state) {
            state.setBuffer(Math.max(0.0D, state.getBuffer() - bufferDecayPerTick));
            state.setViolationLevel(Math.max(0.0D, state.getViolationLevel() - vlDecayPerTick));
        }
    }

    public ViolationState getState(UUID uniqueId, String checkId) {
        Map<String, ViolationState> playerStates = states.get(uniqueId);
        if (playerStates == null) {
            return null;
        }
        return playerStates.get(checkId);
    }

    public Map<String, ViolationState> getStates(UUID uniqueId) {
        Map<String, ViolationState> playerStates = states.get(uniqueId);
        if (playerStates == null) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(playerStates);
    }

    public void clear(UUID uniqueId) {
        states.remove(uniqueId);
    }

    private ViolationState getOrCreateState(UUID uniqueId, String checkId) {
        Map<String, ViolationState> playerStates = states.computeIfAbsent(uniqueId, key -> new ConcurrentHashMap<>());
        return playerStates.computeIfAbsent(checkId, key -> new ViolationState());
    }
}
