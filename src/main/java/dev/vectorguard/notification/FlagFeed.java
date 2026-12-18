package dev.vectorguard.notification;

import dev.vectorguard.check.Check;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/** The most recent flags across all players, for the live feed in the GUI. */
public final class FlagFeed {
    private static final int CAPACITY = 200;

    public record Flag(long timeMillis, UUID player, String playerName, String checkId, String checkName,
                       double vl, String details) {
    }

    private final Deque<Flag> flags = new ArrayDeque<>();

    public synchronized void add(Player player, Check check, double vl, String details) {
        if (flags.size() >= CAPACITY) {
            flags.removeLast();
        }
        flags.addFirst(new Flag(System.currentTimeMillis(), player.getUniqueId(), player.getName(),
            check.getId(), check.getDisplayName(), vl, details));
    }

    /** Newest first. */
    public synchronized List<Flag> recent() {
        return new ArrayList<>(flags);
    }

    public synchronized void clear() {
        flags.clear();
    }
}
