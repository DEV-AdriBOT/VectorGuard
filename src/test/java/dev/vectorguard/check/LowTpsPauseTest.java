package dev.vectorguard.check;

import dev.vectorguard.check.combat.AutoClickerCheck;
import dev.vectorguard.check.combat.TimerCheck;
import dev.vectorguard.check.movement.GroundSpoofCheck;
import dev.vectorguard.check.movement.PredictionCheck;
import dev.vectorguard.check.packet.BadPacketsCheck;
import dev.vectorguard.check.world.FastBreakCheck;
import dev.vectorguard.check.world.PlaceCheck;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which checks keep running while the server lags. */
class LowTpsPauseTest {

    @Test
    void perPacketChecksKeepRunning() {
        assertFalse(new PredictionCheck(null).pausesOnLowTps());
        assertFalse(new GroundSpoofCheck(null).pausesOnLowTps());
        assertFalse(new PlaceCheck(null).pausesOnLowTps());
        assertFalse(new BadPacketsCheck(null).pausesOnLowTps());
    }

    @Test
    void tickTimedChecksPause() {
        assertTrue(new TimerCheck(null).pausesOnLowTps());
        assertTrue(new FastBreakCheck(null).pausesOnLowTps());
        assertTrue(new AutoClickerCheck(null).pausesOnLowTps());
    }
}
