package dev.vectorguard.notification;

import dev.vectorguard.VectorGuardPlugin;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Sends alerts to a Discord webhook for off-server monitoring.
 * Runs I/O on a dedicated thread pool to avoid blocking the main thread.
 */
public final class DiscordWebhook {
    private final VectorGuardPlugin plugin;
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "VectorGuard-Discord");
        t.setDaemon(true);
        return t;
    });

    private boolean enabled;
    private String webhookUrl;
    private double minVl;
    private boolean includePlayerInfo;
    private long cooldownMs;

    public DiscordWebhook(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        this.enabled = plugin.getConfig().getBoolean("notifications.discord.enabled", false);
        this.webhookUrl = plugin.getConfig().getString("notifications.discord.webhook-url", "");
        this.minVl = plugin.getConfig().getDouble("notifications.discord.min-vl", 5.0);
        this.includePlayerInfo = plugin.getConfig().getBoolean("notifications.discord.include-player-info", true);
        this.cooldownMs = plugin.getConfig().getLong("notifications.discord.cooldown-ms", 10000L);
    }

    public void sendAlert(UUID playerUuid, String playerName, String checkName, double vl, String details, int ping) {
        if (!enabled || webhookUrl == null || webhookUrl.isEmpty()) return;
        if (vl < minVl) return;

        long now = System.currentTimeMillis();
        Long lastSent = cooldowns.get(playerUuid);
        if (lastSent != null && now - lastSent < cooldownMs) return;
        cooldowns.put(playerUuid, now);

        String json = buildPayload(playerName, playerUuid, checkName, vl, details, ping);
        executor.submit(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) URI.create(webhookUrl).toURL().openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(json.getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    plugin.getLogger().warning("[Discord] Webhook returned HTTP " + code);
                }
                conn.disconnect();
            } catch (Exception e) {
                plugin.getLogger().warning("[Discord] Failed to send webhook: " + e.getMessage());
            }
        });
    }

    private String buildPayload(String playerName, UUID uuid, String checkName, double vl, String details, int ping) {
        StringBuilder desc = new StringBuilder();
        desc.append("**Player:** ").append(escapeJson(playerName)).append("\\n");
        desc.append("**Check:** ").append(escapeJson(checkName)).append("\\n");
        desc.append(String.format(Locale.ROOT, "**VL:** %.2f\\n", vl));
        desc.append("**Details:** ").append(escapeJson(details)).append("\\n");

        if (includePlayerInfo) {
            desc.append("**UUID:** `").append(uuid).append("`\\n");
            desc.append(String.format(Locale.ROOT, "**Ping:** %dms\\n", ping));
        }

        // Determine color based on VL severity
        int color;
        if (vl >= 12.0) {
            color = 0xFF0000; // Red — punishment threshold
        } else if (vl >= 6.0) {
            color = 0xFF8C00; // Orange — setback threshold
        } else {
            color = 0xFFD700; // Gold — alert threshold
        }

        return String.format(
            "{\"embeds\":[{\"title\":\"\u26A0\uFE0F VectorGuard Alert\",\"description\":\"%s\",\"color\":%d,\"footer\":{\"text\":\"VectorGuard Combat Anti-Cheat\"},\"timestamp\":\"%s\"}]}",
            desc.toString(),
            color,
            java.time.Instant.now().toString()
        );
    }

    private static String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
    }

    public void clearPlayer(UUID playerId) {
        cooldowns.remove(playerId);
    }

    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
