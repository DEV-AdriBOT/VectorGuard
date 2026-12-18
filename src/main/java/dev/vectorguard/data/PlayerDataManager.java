package dev.vectorguard.data;

import dev.vectorguard.VectorGuardPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerDataManager implements Listener {
    private final VectorGuardPlugin plugin;
    private final Map<UUID, PlayerData> dataMap = new ConcurrentHashMap<>();

    private final int maxRotationHistory;
    private final int maxAttackHistory;
    private final int maxInventoryClickHistory;

    public PlayerDataManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
        this.maxRotationHistory = plugin.getConfig().getInt("analysis.max-rotation-history", 160);
        this.maxAttackHistory = plugin.getConfig().getInt("analysis.max-attack-history", 80);
        this.maxInventoryClickHistory = plugin.getConfig().getInt("analysis.max-inventory-click-history", 120);
    }

    public PlayerData getOrCreate(Player player) {
        return dataMap.computeIfAbsent(player.getUniqueId(), uuid -> new PlayerData(uuid, maxRotationHistory, maxAttackHistory, maxInventoryClickHistory));
    }

    public PlayerData get(UUID uniqueId) {
        return dataMap.get(uniqueId);
    }

    public void remove(UUID uniqueId) {
        dataMap.remove(uniqueId);
    }

    public void tickPlayer(Player player, long tick) {
        PlayerData data = getOrCreate(player);
        data.initSession(tick);

        // Players the movement engine tracks get their setback from its last verified ground position;
        // the client's own on-ground flag can be spoofed.
        if (!player.isDead() && player.isOnGround() && plugin.getMovementManager().tracker(player) == null) {
            data.setSetbackLocation(player.getLocation());
        }

        // Record position snapshot every tick for interpolation
        data.recordPosition(tick, System.currentTimeMillis(),
            player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(),
            player.getLocation().getYaw(), player.getLocation().getPitch(),
            player.isOnGround(), player.isSprinting());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        getOrCreate(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        resetMovement(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        resetMovement(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        resetMovement(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        resetMovement(event.getPlayer());
    }

    /** Called after a server lag spike: buffered packets arrive in a burst once the server catches up. */
    public void resetAllMovement() {
        // The movement engine is not reset: it predicts each packet on its own, so a server lag spike
        // changes nothing for it, and a reset would leave everyone unjudged for a few packets.
        for (PlayerData data : dataMap.values()) {
            data.resetMovementTracking();
        }
    }

    private void resetMovement(Player player) {
        PlayerData data = dataMap.get(player.getUniqueId());
        if (data != null) {
            data.resetMovementTracking();
        }
        plugin.getMovementManager().reset(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uniqueId = event.getPlayer().getUniqueId();
        remove(uniqueId);
        plugin.getMovementManager().remove(uniqueId);
        plugin.getStrictness().forget(uniqueId);
        plugin.getPreventionManager().forget(uniqueId);
        plugin.getCheckManager().handlePlayerQuit(uniqueId);
        plugin.getViolationManager().clear(uniqueId);
        plugin.getAdminNotifier().clearPlayer(uniqueId);
        plugin.getDiscordWebhook().clearPlayer(uniqueId);
    }
}
