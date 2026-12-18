package dev.vectorguard.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Paging for history listings: newest first, 1-based pages clamped to the valid range. */
public final class HistoryPaging {
    private HistoryPaging() {
    }

    public static List<HistoryEntry> page(List<HistoryEntry> oldestFirst, int page, int pageSize) {
        List<HistoryEntry> newestFirst = new ArrayList<>(oldestFirst);
        Collections.reverse(newestFirst);
        int current = clamp(page, newestFirst.size(), pageSize);
        int from = (current - 1) * pageSize;
        return newestFirst.subList(Math.min(from, newestFirst.size()), Math.min(from + pageSize, newestFirst.size()));
    }

    public static int pageCount(int entries, int pageSize) {
        return Math.max(1, (entries + pageSize - 1) / pageSize);
    }

    public static int clamp(int page, int entries, int pageSize) {
        return Math.max(1, Math.min(page, pageCount(entries, pageSize)));
    }
}
