package dev.vectorguard.punish;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.api.event.VectorGuardPunishEvent;
import dev.vectorguard.check.Check;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.i18n.Messages;
import dev.vectorguard.violation.ViolationState;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PunishmentPipeline {
    private final VectorGuardPlugin plugin;

    // Resolved lazily per check; cleared on reload.
    private final Map<String, PunishmentSettings> settingsByCheck = new ConcurrentHashMap<>();

    private LoggingPolicy logging = new LoggingPolicy(false, true, true);

    private long alertCooldownMs;
    private long setbackCooldownMs;
    private boolean alertsEnabled = true;
    private boolean setbacksEnabled = true;
    private boolean punishEnabled = true;
    private long punishCooldownMs;

    public PunishmentPipeline(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        settingsByCheck.clear();
        logging = new LoggingPolicy(
            plugin.getConfig().getBoolean("logging.console-all-flags", false),
            plugin.getConfig().getBoolean("logging.console-alert-flags", true),
            plugin.getConfig().getBoolean("logging.console-alerts", true));

        this.alertCooldownMs = plugin.getConfig().getLong("punishments.alert-cooldown-ms", 2500L);
        this.setbackCooldownMs = plugin.getConfig().getLong("punishments.setback-cooldown-ms", 900L);
        this.alertsEnabled = plugin.getConfig().getBoolean("punishments.alerts-enabled", true);
        this.setbacksEnabled = plugin.getConfig().getBoolean("punishments.setbacks-enabled", true);
        this.punishEnabled = plugin.getConfig().getBoolean("punishments.punish-enabled", true);
        this.punishCooldownMs = plugin.getConfig().getLong("punishments.punish-cooldown-ms", 30000L);
    }

    /** Global switch for setbacks, also honoured by the movement checks' instant setbacks. */
    public boolean setbacksEnabled() {
        return setbacksEnabled;
    }

    public PunishmentSettings settingsFor(Check check) {
        return settingsByCheck.computeIfAbsent(check.getId(), id -> PunishmentSettings.resolve(
            plugin.getConfig().getConfigurationSection("punishments"),
            plugin.getConfig().getConfigurationSection(check.getConfigPath() + ".punishments")));
    }

    public void logFlag(Player player, Check check, double evidence, ViolationState state, String details) {
        double vl = state.getViolationLevel();
        if (!logging.shouldLogFlag(vl, settingsFor(check).alertVl())) {
            return;
        }
        plugin.getLogger().info("[" + check.getId() + "] " + player.getName()
            + " | ev=" + Messages.fmt(evidence)
            + " buf=" + Messages.fmt(state.getBuffer())
            + " vl=" + Messages.fmt(vl)
            + " | " + details);
    }

    public void handleFailure(Player player, PlayerData data, Check check, ViolationState state, long nowMillis, String details) {
        double vl;
        synchronized (state) {
            vl = state.getViolationLevel();
        }

        PunishmentSettings settings = settingsFor(check);
        // Strictness profiles move the whole ladder for their players.
        double scale = plugin.getStrictness().profile(player).thresholdMultiplier();

        if (alertsEnabled && vl >= settings.alertVl() * scale) {
            maybeAlert(player, check, state, details, nowMillis, vl);
        }

        if (check.isAlertOnly()) {
            return;
        }

        if (setbacksEnabled && check.setsBack() && vl >= settings.setbackVl() * scale) {
            maybeSetback(player, data, check, state, nowMillis);
        }

        if (punishEnabled && check.punishes() && vl >= settings.punishVl() * scale) {
            // A kicked player stays in the world until the end of the tick and its last position is sent
            // to everyone: undo the cheated move first, whatever the setback cooldown says.
            if (setbacksEnabled && check.setsBack()) {
                plugin.getMovementManager().setback(player, data.getSetbackLocation());
            }
            maybePunish(player, check, settings, state, nowMillis, vl);
        }
    }

    private void maybeAlert(Player player, Check check, ViolationState state, String details, long nowMillis, double vl) {
        synchronized (state) {
            if (nowMillis - state.getLastAlertMillis() < alertCooldownMs) {
                return;
            }
            state.setLastAlertMillis(nowMillis);
        }

        String message = plugin.getMessages().get("alert",
            "%player%", player.getName(),
            "%check%", check.getDisplayName(),
            "%vl%", Messages.fmt(vl),
            "%details%", details);

        if (logging.alerts()) {
            plugin.getLogger().warning(message);
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (plugin.getAlertPreferences().receives(online, vl)) {
                online.sendMessage(message);
            }
        }

        // Enhanced admin notifications (sound + clickable actions)
        plugin.getAdminNotifier().notifyAdmins(player, check.getDisplayName(), vl, details);

        // Discord webhook notification
        plugin.getDiscordWebhook().sendAlert(
            player.getUniqueId(), player.getName(),
            check.getDisplayName(), vl, details, player.getPing());
    }

    private void maybeSetback(Player player, PlayerData data, Check check, ViolationState state, long nowMillis) {
        synchronized (state) {
            if (nowMillis - state.getLastSetbackMillis() < setbackCooldownMs) {
                return;
            }
            state.setLastSetbackMillis(nowMillis);
        }

        // The movement engine's last verified ground position when it tracks the player, else the last known one.
        if (!plugin.getMovementManager().setback(player, data.getSetbackLocation())) {
            return;
        }

        if (plugin.getDebugManager().isDebugEnabled(player.getUniqueId())) {
            plugin.getDebugManager().publishDebug(player, check.getDisplayName(), "setback-applied");
        }
    }

    private void maybePunish(Player player, Check check, PunishmentSettings settings, ViolationState state, long nowMillis, double vl) {
        synchronized (state) {
            if (nowMillis - state.getLastPunishMillis() < punishCooldownMs) {
                return;
            }
            state.setLastPunishMillis(nowMillis);
        }

        VectorGuardPunishEvent event = new VectorGuardPunishEvent(player, check.getId(), check.getDisplayName(), vl,
            new ArrayList<>(settings.render(player.getName(), check.getDisplayName(), vl)));
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }

        CommandSender console = Bukkit.getConsoleSender();
        for (String command : new ArrayList<>(event.getCommands())) {
            if (command != null && !command.isBlank()) {
                Bukkit.dispatchCommand(console, command);
            }
        }
    }
}
