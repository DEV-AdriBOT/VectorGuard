package dev.vectorguard.packet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionIdsTest {

    @Test
    void idsSurviveViaVersionShortTruncation() {
        for (int i = 0; i < 25_000; i++) {
            int id = TransactionIds.next();
            // ViaVersion sends (short) id to pre-1.17 clients and turns the answer back into an int.
            int roundTrip = (short) id;
            assertEquals(id, roundTrip);
            assertTrue(TransactionIds.isOurs(roundTrip));
        }
    }

    @Test
    void vanillaWindowIdsAreNotOurs() {
        for (int id = 0; id <= 255; id++) {
            assertFalse(TransactionIds.isOurs(id));
        }
        assertFalse(TransactionIds.isOurs(-1));
    }
}
