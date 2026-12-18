package dev.vectorguard.proxy.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import dev.vectorguard.proxy.CompanionSecret;
import dev.vectorguard.proxy.ProxyMessage;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/**
 * VectorGuard on Velocity: tells each backend the player's real protocol version, which the backend
 * cannot see when ViaVersion/ViaBackwards run on the proxy. Loaded from velocity-plugin.json; the
 * Bukkit part of the jar is not used here.
 */
public final class VelocityCompanion {
    private static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.from(ProxyMessage.CHANNEL);

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private String secret;

    @Inject
    public VelocityCompanion(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        try {
            String[] loaded = CompanionSecret.loadOrCreate(dataDirectory);
            secret = loaded[0];
            if (loaded[1].equals("created")) {
                logger.info("Generated a new secret in {}. Copy it to proxy.secret in every backend's VectorGuard "
                    + "config.yml and set proxy.companion: true.", CompanionSecret.FILE);
            }
        } catch (IOException e) {
            logger.error("Could not read {}: {}", CompanionSecret.FILE, e.getMessage());
            return;
        }
        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("VectorGuard proxy companion enabled.");
    }

    @Subscribe
    public void onServerConnected(ServerPostConnectEvent event) {
        Player player = event.getPlayer();
        if (secret == null) {
            return;
        }
        UUID uniqueId = player.getUniqueId();
        int protocol = ProxyMessage.viaProtocol(uniqueId);
        if (protocol < 0) {
            protocol = player.getProtocolVersion().getProtocol();
        }
        byte[] data = new ProxyMessage(uniqueId, protocol, System.currentTimeMillis()).encode(secret);
        player.getCurrentServer().ifPresent(connection -> connection.sendPluginMessage(CHANNEL, data));
    }

    /** Clients must never be able to talk on this channel. */
    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (CHANNEL.equals(event.getIdentifier()) && event.getSource() instanceof Player) {
            event.setResult(PluginMessageEvent.ForwardResult.handled());
        }
    }
}
