package dev.vectorguard.history;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HistoryTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static HistoryEntry entry(long time, String details) {
        return new HistoryEntry(time, ID, "Steve", "reach", 1.25, 3.5, 42, details, "", 0);
    }

    @Test
    void roundTripsEveryFieldIncludingAwkwardText() {
        HistoryEntry original = new HistoryEntry(1700000000123L, ID, "Ste\"ve", "velocity", 2.0, 7.125, 87,
            "kb=0.4 \\ \"quoted\" line\nbreak\ttab \u0001 ° ✓", "r:1,2;p:3", 0);
        HistoryEntry decoded = HistoryCodec.decode(HistoryCodec.encode(original));
        assertEquals(original, decoded);
    }

    @Test
    void encodesOneLineFlatObject() {
        String json = HistoryCodec.encode(entry(5L, "a,b:c"));
        assertTrue(json.startsWith("{\"time\":5,\"uuid\":\"" + ID + "\""), json);
        assertEquals(-1, json.indexOf('\n'));
        assertTrue(json.contains("\"details\":\"a,b:c\""), json);
    }

    @Test
    void corruptLinesAreSkipped() {
        assertNull(HistoryCodec.decode(""));
        assertNull(HistoryCodec.decode("{\"time\":\"x\"}"));
        assertNull(HistoryCodec.decode("not json"));
        assertNull(HistoryCodec.decode("{\"time\":1,\"uuid\":\"bad\"}"));
    }

    @Test
    void storeAppendsReadsAndKeepsLineNumbers(@TempDir File dir) throws Exception {
        HistoryStore store = new HistoryStore(dir);
        store.load();
        store.append(entry(1L, "first"));
        store.append(entry(2L, "second"));
        Files.writeString(new File(dir, ID + ".jsonl").toPath(), "garbage\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        store.append(entry(3L, "third"));

        List<HistoryEntry> read = store.read(ID);
        assertEquals(3, read.size());
        assertEquals("third", read.get(2).details());
        assertEquals(4, read.get(2).line());
        assertEquals(ID, store.resolve("steve"));
    }

    @Test
    void nameIndexSurvivesRestartAndFollowsRenames(@TempDir File dir) throws Exception {
        HistoryStore store = new HistoryStore(dir);
        store.load();
        store.append(entry(1L, "x"));
        store.append(new HistoryEntry(2L, ID, "Alex", "reach", 1, 1, 1, "y", "", 0));

        HistoryStore reopened = new HistoryStore(dir);
        reopened.load();
        assertEquals(ID, reopened.resolve("ALEX"));
        assertNull(reopened.resolve("steve"));
        assertEquals("Alex", reopened.lastName(ID));
    }

    @Test
    void pruneDropsOldEntriesAndEmptyFiles(@TempDir File dir) throws Exception {
        HistoryStore store = new HistoryStore(dir);
        store.load();
        store.append(entry(100L, "old"));
        store.append(entry(200L, "new"));
        assertEquals(1, store.prune(150L));
        assertEquals(List.of("new"), store.read(ID).stream().map(HistoryEntry::details).toList());
        assertEquals(1, store.prune(1000L));
        assertTrue(store.read(ID).isEmpty());
        assertTrue(!new File(dir, ID + ".jsonl").exists());
    }

    @Test
    void pagingIsNewestFirstAndClamped() {
        List<HistoryEntry> entries = new ArrayList<>();
        for (int i = 1; i <= 23; i++) entries.add(entry(i, "e" + i));
        assertEquals(3, HistoryPaging.pageCount(23, 10));
        assertEquals("e23", HistoryPaging.page(entries, 1, 10).get(0).details());
        assertEquals(3, HistoryPaging.page(entries, 3, 10).size());
        assertEquals("e3", HistoryPaging.page(entries, 99, 10).get(0).details());
        assertEquals(1, HistoryPaging.pageCount(0, 10));
        assertTrue(HistoryPaging.page(List.of(), 1, 10).isEmpty());
    }
}
