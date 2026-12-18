package dev.vectorguard.proxy.bungee;

import dev.vectorguard.proxy.CompanionSecret;
import dev.vectorguard.proxy.ProxyMessage;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;

import java.io.IOException;
import java.util.UUID;

/**
 * VectorGuard on BungeeCord/Waterfall: tells each backend the player's real protocol version, which
 * the backend cannot see when ViaVersion/ViaBackwards run on the proxy. Loaded from bungee.yml; the
 * Bukkit part of the jar is not used here.
 */
public final class BungeeCompanion extends Plugin implements Listener {
    private String secret;

    @Override
    public void onEnable() {
        try {
            String[] loaded = CompanionSecret.loadOrCreate(getDataFolder().toPath());
            secret = loaded[0];
            if (loaded[1].equals("created")) {
                getLogger().info("Generated a new secret in " + CompanionSecret.FILE
                    + ". Copy it to proxy.secret in every backend's VectorGuard config.yml and set proxy.companion: true.");
            }
        } catch (IOException e) {
            getLogger().severe("Could not read " + CompanionSecret.FILE + ": " + e.getMessage());
            return;
        }
        getProxy().registerChannel(ProxyMessage.CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getLogger().info("VectorGuard proxy companion enabled.");
    }

    @EventHandler
    public void onSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        Server server = player.getServer();
        if (server == null || secret == null) {
            return;
        }
        UUID uniqueId = player.getUniqueId();
        int protocol = ProxyMessage.viaProtocol(uniqueId);
        if (protocol < 0) {
            protocol = player.getPendingConnection().getVersion();
        }
        server.sendData(ProxyMessage.CHANNEL, new ProxyMessage(uniqueId, protocol, System.currentTimeMillis()).encode(secret));
    }

    /** Clients must never be able to talk on this channel. */
    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (ProxyMessage.CHANNEL.equals(event.getTag()) && event.getSender() instanceof ProxiedPlayer) {
            event.setCancelled(true);
        }
    }
}
