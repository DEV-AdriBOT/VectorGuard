package dev.vectorguard.history;

import java.util.UUID;

/**
 * One recorded flag. {@code snapshot} holds the compact evidence capture (may be empty);
 * {@code line} is the entry's 1-based position in the player's file and is only set when read back.
 */
public record HistoryEntry(long time, UUID uuid, String name, String check, double evidence, double vl,
                           int ping, String details, String snapshot, int line) {
    public HistoryEntry withLine(int line) {
        return new HistoryEntry(time, uuid, name, check, evidence, vl, ping, details, snapshot, line);
    }
}
