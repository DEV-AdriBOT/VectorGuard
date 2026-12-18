package dev.vectorguard.check.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldChecksTest {

    @Test
    void topFaceIsOnlyClickableFromAbove() {
        // Block at y=63; standing on it, eye at 65.62
        assertTrue(PlaceGeometry.faceVisible(0, 1, 0, 0.5, 65.62, 0.5, 0, 63, 0, 0.03));
        // Bottom face of the same block from above: impossible
        assertFalse(PlaceGeometry.faceVisible(0, -1, 0, 0.5, 65.62, 0.5, 0, 63, 0, 0.03));
    }

    @Test
    void sideFaceMustFaceTheEye() {
        // Player north of the block (smaller z): the north face (-z) is visible, the south face is not.
        assertTrue(PlaceGeometry.faceVisible(0, 0, -1, 0.5, 64.6, -1.5, 0, 63, 0, 0.03));
        assertFalse(PlaceGeometry.faceVisible(0, 0, 1, 0.5, 64.6, -1.5, 0, 63, 0, 0.03));
    }

    @Test
    void scaffoldUnderFeetWhileLookingAheadMissesTheRay() {
        // Bridging east, standing on x=0, placing against the east face of the block below the feet
        // while looking straight ahead (pitch 0) instead of down at it.
        assertFalse(PlaceGeometry.rayHitsBlock(0.5, 65.62, 0.5, -90, 0, 4.5, 0, 63, 0, 0.05));
        // Looking down at it, as a legitimate bridger does.
        assertTrue(PlaceGeometry.rayHitsBlock(0.5, 65.62, 0.5, -90, 80, 4.5, 0, 63, 0, 0.05));
    }

    @Test
    void rayStopsAtTheReach() {
        // A block 6 blocks ahead (yaw 0 looks towards +z) is out of the 4.5 reach.
        assertFalse(PlaceGeometry.rayHitsBlock(0.5, 64.5, 0.5, 0, 0, 4.5, 0, 64, 6, 0.0));
        assertTrue(PlaceGeometry.rayHitsBlock(0.5, 64.5, 0.5, 0, 0, 4.5, 0, 64, 4, 0.0));
    }

    @Test
    void distanceIsToTheClosestPointOfTheBlock() {
        assertEquals(0.0, PlaceGeometry.distanceToBlock(0.5, 64.5, 0.5, 0, 64, 0), 1.0E-9);
        assertEquals(2.5, PlaceGeometry.distanceToBlock(0.5, 64.5, 0.5, 0, 64, 3), 1.0E-9);
    }

    @Test
    void fabricatedCursorIsRejected() {
        assertTrue(PlaceGeometry.cursorValid(0.5F, 1.0F, 0.25F));
        assertFalse(PlaceGeometry.cursorValid(0.5F, 1.7F, 0.25F));
        assertFalse(PlaceGeometry.cursorValid(Float.NaN, 0.5F, 0.5F));
    }

    @Test
    void breakTakesTheVanillaNumberOfTicks() {
        // Stone with a wooden pickaxe: speed 1/15 per tick, so 15 ticks.
        double speed = 1.0 / 15.0;
        BreakProgress dig = new BreakProgress();
        dig.start(0, 64, 0);
        for (int i = 0; i < 14; i++) {
            dig.tick(speed);
        }
        // Finishing on the 15th tick (start tick included) is legitimate.
        assertFalse(dig.finishedTooEarly(speed, 1.0, 0));
    }

    @Test
    void speedMineIsTooEarly() {
        double speed = 1.0 / 15.0;
        BreakProgress dig = new BreakProgress();
        dig.start(0, 64, 0);
        // A 1.3x speed-mine finishes after 11-12 ticks, which vanilla's 70% rule lets through.
        for (int i = 0; i < 10; i++) {
            dig.tick(speed);
        }
        assertTrue(dig.finishedTooEarly(speed, 1.0, 2));
    }
}
