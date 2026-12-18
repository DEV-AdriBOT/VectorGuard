package dev.vectorguard.exempt;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class BedrockDetectorTest {
    private final UUID bedrock = UUID.randomUUID();
    private final UUID javaPlayer = UUID.randomUUID();

    public boolean isFloodgatePlayer(UUID id) { return bedrock.equals(id); }
    public Object connectionByUuid(UUID id) { return bedrock.equals(id) ? this : null; }
    public boolean unavailable(UUID id) { throw new IllegalStateException(); }

    private boolean lookup(String method, UUID id) throws Exception {
        return BedrockDetector.confirmed(this, getClass().getMethod(method, UUID.class), id,
            Logger.getAnonymousLogger());
    }

    @Test
    void floodgateFalseDoesNotGrantBypass() throws Exception {
        assertTrue(lookup("isFloodgatePlayer", bedrock));
        assertFalse(lookup("isFloodgatePlayer", javaPlayer));
    }

    @Test
    void geyserRequiresAnActiveConnection() throws Exception {
        assertTrue(lookup("connectionByUuid", bedrock));
        assertFalse(lookup("connectionByUuid", javaPlayer));
    }

    @Test
    void failedLookupsDoNotGrantBypass() throws Exception {
        assertFalse(lookup("unavailable", javaPlayer));
    }
}
