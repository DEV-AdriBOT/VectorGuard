package dev.vectorguard.api.event;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorGuardEventsTest {
    @Test
    void punishEventIsCancellableAndCommandsAreEditable() {
        var event = new VectorGuardPunishEvent(null, "reach", "Reach", 12.0, new ArrayList<>(List.of("kick Steve")));
        assertFalse(event.isCancelled());
        event.getCommands().add("say hi");
        event.setCancelled(true);
        assertTrue(event.isCancelled());
        assertEquals(List.of("kick Steve", "say hi"), event.getCommands());
        assertFalse(event.isAsynchronous());
    }

    @Test
    void eventsExposeTheirHandlerLists() {
        var flag = new VectorGuardFlagEvent(null, "timer", "Timer", "packet", 1.5, 3.0, "balance=300ms", false);
        assertSame(VectorGuardFlagEvent.getHandlerList(), flag.getHandlers());
        assertEquals("packet", flag.getCategory());
        assertFalse(flag.isAsynchronous());
    }
}
