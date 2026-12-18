package dev.vectorguard.history;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Persists every flag to disk on a single background thread and answers history lookups. */
public final class HistoryManager {
    private static final long DAY_TICKS = 20L * 60L * 60L * 24L;

    private final VectorGuardPlugin plugin;
    private final HistoryStore store;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "VectorGuard-History");
        thread.setDaemon(true);
        return thread;
    });

    private volatile boolean enabled = true;
    private volatile int retentionDays = 30;
    private int pageSize = 10;
    private volatile int snapshotTicks = 60;
    private BukkitTask pruneTask;

    public HistoryManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
        this.store = new HistoryStore(new File(plugin.getDataFolder(), "history"));
    }

    public void start() {
        submit(() -> {
            store.load();
            prune();
        });
        pruneTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> submit(this::prune), DAY_TICKS, DAY_TICKS);
    }

    public void reload() {
        enabled = plugin.getConfig().getBoolean("history.enabled", true);
        retentionDays = plugin.getConfig().getInt("history.retention-days", 30);
        pageSize = Math.max(1, plugin.getConfig().getInt("history.page-size", 10));
        snapshotTicks = Math.max(0, Math.min(60, plugin.getConfig().getInt("history.snapshot-ticks", 60)));
    }

    public void shutdown() {
        if (pruneTask != null) {
            pruneTask.cancel();
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(5, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("History writer did not finish in time; the last flags may be missing.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Main thread: builds the entry, with a snapshot of the last seconds, and hands the file write to the history thread. */
    public void record(Player player, PlayerData data, String checkId, double evidence, double vl, String details) {
        if (!enabled) {
            return;
        }
        long tick = plugin.getCurrentTick();
        String snapshot = snapshotTicks <= 0 ? "" : EvidenceSnapshot.capture(
            data.getRecentRotations(tick, snapshotTicks), data.getPositionHistory(), tick, snapshotTicks);
        HistoryEntry entry = new HistoryEntry(System.currentTimeMillis(), player.getUniqueId(), player.getName(),
            checkId, evidence, vl, player.getPing(), details, snapshot, 0);
        submit(() -> store.append(entry));
    }

    /**
     * Looks up a player's entries (oldest first) off the main thread and delivers them on it.
     * The callback receives null when the name is unknown.
     */
    public void query(String name, Consumer<Lookup> callback) {
        UUID known = resolveOnMain(name);
        submit(() -> {
            UUID uuid = known != null ? known : store.resolve(name);
            Lookup lookup = null;
            if (uuid != null) {
                String display = store.lastName(uuid);
                lookup = new Lookup(uuid, display != null ? display : name, store.read(uuid));
            }
            Lookup result = lookup;
            Bukkit.getScheduler().runTask(plugin, () -> callback.accept(result));
        });
    }

    public record Lookup(UUID uuid, String name, List<HistoryEntry> entries) {
    }

    public int getPageSize() {
        return pageSize;
    }

    public List<String> knownNames() {
        return store.knownNames();
    }

    private UUID resolveOnMain(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        // Cached lookup only: never triggers a request to Mojang.
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached != null ? cached.getUniqueId() : null;
    }

    private void prune() throws IOException {
        int days = retentionDays;
        if (days <= 0) {
            return;
        }
        int removed = store.prune(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days));
        if (removed > 0) {
            plugin.getLogger().info("History: removed " + removed + " entries older than " + days + " days.");
        }
    }

    private interface IoTask {
        void run() throws IOException;
    }

    private void submit(IoTask task) {
        try {
            writer.execute(() -> {
                try {
                    task.run();
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "History I/O failed: " + e.getMessage(), e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Plugin is disabling; nothing more is written.
        }
    }
}
