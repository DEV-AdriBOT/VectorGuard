package dev.vectorguard.history;

import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.data.model.RotationSample;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceSnapshotTest {
    private static RotationSample rotation(long tick, float dYaw, float dPitch) {
        return new RotationSample(0L, tick, 0F, 0F, dYaw, dPitch, 0F, 0F);
    }

    private static PositionSnapshot position(long tick, double x, double y, boolean ground) {
        return new PositionSnapshot(tick, 0L, x, y, 0.0, 0F, 0F, ground, false);
    }

    @Test
    void capturesOnlyTheWindowRelativeToTheFlag() {
        List<RotationSample> rotations = List.of(rotation(10, 1F, 0F), rotation(95, 30.5F, -2.25F), rotation(100, -4F, 1F));
        List<PositionSnapshot> positions = List.of(position(98, 1.0, 64.0, true), position(99, 1.2, 64.4, false), position(100, 1.5, 64.5, false));

        String text = EvidenceSnapshot.capture(rotations, positions, 100, 60);
        EvidenceSnapshot.Parsed parsed = EvidenceSnapshot.parse(text);

        assertEquals(List.of(new EvidenceSnapshot.Rotation(5, 30.5F, -2.25F), new EvidenceSnapshot.Rotation(0, -4F, 1F)), parsed.rotations());
        assertEquals(3, parsed.positions().size());
        EvidenceSnapshot.Position first = parsed.positions().get(0);
        assertEquals(2, first.age());
        assertEquals(-0.5, first.dx(), 1.0E-9);
        assertEquals(-0.5, first.dy(), 1.0E-9);
        assertTrue(first.onGround());
        assertFalse(parsed.positions().get(2).onGround());
    }

    @Test
    void staysUnderTheSizeCapByDroppingOldestSamples() {
        List<RotationSample> rotations = new ArrayList<>();
        List<PositionSnapshot> positions = new ArrayList<>();
        for (int tick = 0; tick <= 300; tick++) {
            rotations.add(rotation(tick, -123.45F, 67.89F));
            rotations.add(rotation(tick, -123.45F, 67.89F));
            positions.add(position(tick, tick * 1000.123, -64.0 + tick, true));
        }
        String text = EvidenceSnapshot.capture(rotations, positions, 300, 300);
        assertTrue(text.length() <= EvidenceSnapshot.MAX_LENGTH, "length=" + text.length());
        EvidenceSnapshot.Parsed parsed = EvidenceSnapshot.parse(text);
        assertEquals(0, parsed.rotations().get(parsed.rotations().size() - 1).age());
        assertEquals(0, parsed.positions().get(parsed.positions().size() - 1).age());
    }

    @Test
    void emptyInputGivesEmptySnapshotAndParsesBack() {
        assertEquals("", EvidenceSnapshot.capture(List.of(), List.of(), 100, 60));
        assertTrue(EvidenceSnapshot.parse("").rotations().isEmpty());
        assertTrue(EvidenceSnapshot.parse("r:x,y;1,2|p:bad").rotations().isEmpty());
    }

    @Test
    void summaryReportsExtremesAirTimeAndPath() {
        EvidenceSnapshot.Parsed parsed = new EvidenceSnapshot.Parsed(
            List.of(new EvidenceSnapshot.Rotation(2, 10F, 1F), new EvidenceSnapshot.Rotation(1, -30F, -5F)),
            List.of(new EvidenceSnapshot.Position(2, -0.6, 0, -0.8, true, false),
                new EvidenceSnapshot.Position(1, 0, 0, 0, false, false),
                new EvidenceSnapshot.Position(0, 0, 0, 0, false, false)));
        EvidenceSnapshot.Summary summary = EvidenceSnapshot.summarize(parsed);
        assertEquals(30.0, summary.maxYaw(), 1.0E-9);
        assertEquals(20.0, summary.meanYaw(), 1.0E-9);
        assertEquals(5.0, summary.maxPitch(), 1.0E-9);
        assertEquals(2, summary.airTicks());
        assertEquals(1.0, summary.horizontalPath(), 1.0E-9);
    }

    @Test
    void snapshotSurvivesTheHistoryCodec() {
        String text = EvidenceSnapshot.capture(List.of(rotation(100, 1.5F, 2F)), List.of(position(100, 0, 64, true)), 100, 60);
        HistoryEntry entry = new HistoryEntry(1L, java.util.UUID.randomUUID(), "a", "aimbot-v1", 1, 1, 1, "d", text, 0);
        assertEquals(text, HistoryCodec.decode(HistoryCodec.encode(entry)).snapshot());
    }
}
