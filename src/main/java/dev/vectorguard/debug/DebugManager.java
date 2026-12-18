package dev.vectorguard.debug;

import dev.vectorguard.VectorGuardPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class DebugManager {
    private final VectorGuardPlugin plugin;
    private final Set<UUID> debuggedPlayers = new HashSet<>();
    private boolean debugAll;
    private boolean verbose;

    public DebugManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        debuggedPlayers.clear();
        debugAll = false;
        verbose = plugin.getConfig().getBoolean("debug.verbose", false);
        List<String> configured = plugin.getConfig().getStringList("debug.enabled-players");
        for (String raw : configured) {
            if (raw.equals("*")) {
                debugAll = true;
                continue;
            }
            try {
                debuggedPlayers.add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Invalid UUID in debug.enabled-players: " + raw);
            }
        }
    }

    public boolean toggleDebug(Player target) {
        UUID uniqueId = target.getUniqueId();
        if (debuggedPlayers.contains(uniqueId)) {
            debuggedPlayers.remove(uniqueId);
            return false;
        }

        debuggedPlayers.add(uniqueId);
        return true;
    }

    /**
     * Toggle debug for ALL players. When enabled, every player is treated
     * as debug-enabled regardless of the per-player set.
     */
    public boolean toggleDebugAll() {
        debugAll = !debugAll;
        return debugAll;
    }

    public boolean isDebugAll() {
        return debugAll;
    }

    public boolean isDebugEnabled(UUID uniqueId) {
        return debugAll || debuggedPlayers.contains(uniqueId);
    }

    public void publishDebug(Player suspect, String checkName, String details) {
        if (!isDebugEnabled(suspect.getUniqueId())) {
            return;
        }

        String message = plugin.getMessages().get("debug-line",
            "%player%", suspect.getName(),
            "%check%", checkName,
            "%details%", details);
        plugin.getLogger().info(message);

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("vectorguard.debug.view")) {
                online.sendMessage(message);
            }
        }
    }

    public void notify(CommandSender sender, String message) {
        sender.sendMessage(plugin.getMessages().get("prefix") + message);
    }
}
