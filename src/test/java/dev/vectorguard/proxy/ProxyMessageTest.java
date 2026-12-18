package dev.vectorguard.proxy;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProxyMessageTest {
    private static final String SECRET = "test-secret";
    private static final UUID PLAYER = UUID.fromString("0f3e1c2a-1111-2222-3333-444455556666");

    @Test
    void roundTrips() {
        ProxyMessage message = new ProxyMessage(PLAYER, 767, 1_000_000L);
        assertEquals(message, ProxyMessage.decode(message.encode(SECRET), SECRET, 1_000_500L));
    }

    @Test
    void rejectsWrongSecret() {
        byte[] data = new ProxyMessage(PLAYER, 47, 1_000_000L).encode("someone-else");
        assertNull(ProxyMessage.decode(data, SECRET, 1_000_000L));
    }

    @Test
    void rejectsTampering() {
        byte[] data = new ProxyMessage(PLAYER, 767, 1_000_000L).encode(SECRET);
        // Flip a bit in the protocol field, e.g. to claim an old client and dodge movement checks.
        data[1 + 16 + 3] ^= 0x01;
        assertNull(ProxyMessage.decode(data, SECRET, 1_000_000L));
    }

    @Test
    void rejectsStaleMessages() {
        byte[] data = new ProxyMessage(PLAYER, 767, 1_000_000L).encode(SECRET);
        assertNull(ProxyMessage.decode(data, SECRET, 1_000_000L + ProxyMessage.MAX_AGE_MILLIS + 1));
    }

    @Test
    void rejectsWithoutConfiguredSecret() {
        byte[] data = new ProxyMessage(PLAYER, 767, 1_000_000L).encode(SECRET);
        assertNull(ProxyMessage.decode(data, "", 1_000_000L));
    }
}
