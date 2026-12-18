package dev.vectorguard;

import dev.vectorguard.check.CheckManager;
import dev.vectorguard.command.VectorGuardCommand;
import dev.vectorguard.config.ConfigUpdater;
import dev.vectorguard.data.LatencyTracker;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.PlayerDataManager;
import dev.vectorguard.debug.DebugManager;
import dev.vectorguard.exempt.ExemptionManager;
import dev.vectorguard.gui.ConfigGuiManager;
import dev.vectorguard.history.HistoryManager;
import dev.vectorguard.hook.VectorGuardExpansion;
import dev.vectorguard.i18n.Messages;
import dev.vectorguard.listener.CombatEventListener;
import dev.vectorguard.listener.ExplosiveCombatListener;
import dev.vectorguard.movement.MovementManager;
import dev.vectorguard.notification.AdminNotifier;
import dev.vectorguard.notification.AlertPreferences;
import dev.vectorguard.notification.DiscordWebhook;
import dev.vectorguard.packet.PacketEventsBridge;
import dev.vectorguard.profile.PerformanceProfiler;
import dev.vectorguard.proxy.ProxyMessage;
import dev.vectorguard.punish.PunishmentPipeline;
import dev.vectorguard.punish.Strictness;
import dev.vectorguard.prevention.PreventionManager;
import dev.vectorguard.notification.FlagFeed;
import dev.vectorguard.util.ServerLagMonitor;
import dev.vectorguard.util.VersionCompat;
import dev.vectorguard.violation.ViolationManager;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

public final class VectorGuardPlugin extends JavaPlugin {
    private long currentTick;
    private final ServerLagMonitor lagMonitor = new ServerLagMonitor();
    private volatile LatencyTracker.Settings latencySettings = new LatencyTracker.Settings(50.0D, 150L, 1500L, 3000L);
    private boolean latencyEnabled = true;
    private int latencyProbeTicks = 20;

    private PlayerDataManager playerDataManager;
    private CheckManager checkManager;
    private ViolationManager violationManager;
    private DebugManager debugManager;
    private PunishmentPipeline punishmentPipeline;
    private PacketEventsBridge packetEventsBridge;
    private ConfigGuiManager configGuiManager;
    private Messages messages;
    private PerformanceProfiler profiler;
    private DiscordWebhook discordWebhook;
    private AdminNotifier adminNotifier;
    private ExemptionManager exemptionManager;
    private HistoryManager historyManager;
    private AlertPreferences alertPreferences;
    private MovementManager movementManager;
    private Strictness strictness;
    private PreventionManager preventionManager;
    private final FlagFeed flagFeed = new FlagFeed();

    @Override
    public void onLoad() {
        VersionCompat.init(getLogger());

        this.packetEventsBridge = new PacketEventsBridge(this);

        try {
            packetEventsBridge.bootstrap();
        } catch (Throwable throwable) {
            getLogger().severe("Failed to bootstrap embedded PacketEvents runtime: " + throwable.getMessage());
            throw new IllegalStateException("Unable to bootstrap PacketEvents", throwable);
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        updateFromDefaults("config.yml");
        updateFromDefaults("messages.yml");
        reloadConfig();

        if (packetEventsBridge == null) {
            this.packetEventsBridge = new PacketEventsBridge(this);
            packetEventsBridge.bootstrap();
        }

        this.messages = new Messages(this);
        messages.reload();

        this.profiler = new PerformanceProfiler(this);
        this.violationManager = new ViolationManager();
        this.debugManager = new DebugManager(this);
        this.discordWebhook = new DiscordWebhook(this);
        this.adminNotifier = new AdminNotifier(this);
        this.exemptionManager = new ExemptionManager(this);
        this.historyManager = new HistoryManager(this);
        this.alertPreferences = new AlertPreferences(this);
        alertPreferences.load();
        this.punishmentPipeline = new PunishmentPipeline(this);
        this.playerDataManager = new PlayerDataManager(this);
        this.movementManager = new MovementManager(this);
        this.strictness = new Strictness(this);
        this.preventionManager = new PreventionManager(this);
        this.checkManager = new CheckManager(this);
        this.configGuiManager = new ConfigGuiManager(this);

        debugManager.reload();
        discordWebhook.reload();
        adminNotifier.reload();
        exemptionManager.reload();
        reloadLatencySettings();
        historyManager.reload();
        historyManager.start();
        punishmentPipeline.reload();
        strictness.reload();
        preventionManager.reload();
        movementManager.reload();
        checkManager.registerDefaults();
        exemptionManager.registerPermissions(checkManager.getChecks());

        Bukkit.getPluginManager().registerEvents(playerDataManager, this);
        Bukkit.getPluginManager().registerEvents(exemptionManager, this);
        Bukkit.getPluginManager().registerEvents(new CombatEventListener(this, playerDataManager, checkManager), this);
        Bukkit.getPluginManager().registerEvents(new ExplosiveCombatListener(this), this);
        Bukkit.getPluginManager().registerEvents(configGuiManager, this);
        Bukkit.getPluginManager().registerEvents(preventionManager, this);
        Bukkit.getPluginManager().registerEvents(movementManager, this);

        packetEventsBridge.bindRuntime(playerDataManager, checkManager);
        try {
            packetEventsBridge.start();
        } catch (Throwable throwable) {
            getLogger().severe("Failed to initialize PacketEvents listener layer: " + throwable.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        // Real client versions from the proxy companion (ViaVersion/ViaBackwards on the proxy hide them).
        getServer().getMessenger().registerIncomingPluginChannel(this, ProxyMessage.CHANNEL,
            (channel, player, data) -> movementManager.onProxyMessage(player, data));
        warnIfProxiedWithoutCompanion();

        registerCommand();
        startTickEngine();

        // Soft dependency: the expansion class is only touched when PlaceholderAPI is present.
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            VectorGuardExpansion.register(this);
        }

        getLogger().info("");
        getLogger().info("╔══════════════════════════════════════════╗");
        getLogger().info("║  VectorGuard v" + getDescription().getVersion());
        getLogger().info("║  Combat & Movement Anti-Cheat for Paper");
        getLogger().info("║  Created by NeonDev");
        getLogger().info("║  GNU GPL v3.0");
        getLogger().info("╚══════════════════════════════════════════╝");
        getLogger().info("");

        getLogger().info(messages.get("plugin-enabled",
            "%count%", String.valueOf(checkManager.getChecks().size()),
            "%version%", VersionCompat.getVersionString()));

        if (!VersionCompat.isSupported()) {
            getLogger().warning(messages.get("version-unsupported", "%version%", VersionCompat.getVersionString()));
        }
    }

    @Override
    public void onDisable() {
        if (packetEventsBridge != null) {
            packetEventsBridge.stop();
        }

        if (discordWebhook != null) {
            discordWebhook.shutdown();
        }

        if (historyManager != null) {
            historyManager.shutdown();
        }

        getLogger().info(messages != null ? messages.get("plugin-disabled") : "VectorGuard disabled.");
    }

    /**
     * Behind a proxy with ViaVersion on it, every client looks like the server's own version here, so
     * older clients would be judged with the wrong physics. The proxy companion fixes that.
     */
    private void warnIfProxiedWithoutCompanion() {
        if (getConfig().getBoolean("proxy.companion", false)) {
            return;
        }
        boolean proxied;
        try {
            proxied = readYamlFlag(new File("spigot.yml"), "settings.bungeecord")
                || readYamlFlag(new File("config", "paper-global.yml"), "proxies.velocity.enabled");
        } catch (Throwable unreadable) {
            return;
        }
        if (proxied) {
            getLogger().warning("This server runs behind a proxy. If ViaVersion/ViaBackwards run on the proxy, install this "
                + "same jar on the proxy and set proxy.companion and proxy.secret here, or older clients may be "
                + "judged with the wrong movement physics.");
        }
    }

    private static boolean readYamlFlag(File file, String path) {
        return file.isFile() && org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file).getBoolean(path, false);
    }

    /** Adds settings introduced by newer versions to the server's file, keeping every existing value. */
    private void updateFromDefaults(String name) {
        try (InputStream defaults = getResource(name)) {
            ConfigUpdater.update(new File(getDataFolder(), name), defaults, getLogger());
        } catch (IOException e) {
            getLogger().warning("Could not update " + name + ": " + e.getMessage());
        }
    }

    private void registerCommand() {
        PluginCommand command = getCommand("vectorguard");
        if (command == null) {
            getLogger().warning("Command /vectorguard was not registered in plugin.yml");
            return;
        }

        VectorGuardCommand executor = new VectorGuardCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void startTickEngine() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            currentTick++;
            long start = System.nanoTime();
            int checkCalls = 0;

            double tickMillis = lagMonitor.recordTick(start);
            if (ServerLagMonitor.isLagSpike(tickMillis, getConfig().getDouble("exemptions.lag-spike-ms", 250.0D))) {
                playerDataManager.resetAllMovement();
            }
            exemptionManager.tick();

            // Sample server-side movement state before draining packets, so changes made last tick
            // are already marked as pending when the packets that may or may not include them are predicted.
            movementManager.preTick(currentTick);
            packetEventsBridge.flushMainThreadQueue();

            boolean probeLatency = latencyEnabled && currentTick % latencyProbeTicks == 0;
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerData data = playerDataManager.getOrCreate(player);
                if (probeLatency) {
                    packetEventsBridge.sendLatencyProbe(player);
                }
                playerDataManager.tickPlayer(player, currentTick);
                checkManager.handleTick(player, data, currentTick);
                checkCalls += checkManager.getChecks().size();
            }

            if (profiler.isActive()) {
                double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;
                profiler.recordTick(elapsedMs, checkCalls);
            }
        }, 1L, 1L);
    }

    public void reloadPluginConfig() {
        reloadConfig();

        if (messages != null) messages.reload();
        debugManager.reload();
        discordWebhook.reload();
        adminNotifier.reload();
        exemptionManager.reload();
        reloadLatencySettings();
        historyManager.reload();
        punishmentPipeline.reload();
        strictness.reload();
        preventionManager.reload();
        movementManager.reload();
        checkManager.reload();
    }

    /** Applies check and punishment values already changed in memory, without rereading disk or resetting debug state. */
    public void applyRuntimeConfig() {
        exemptionManager.reload();
        reloadLatencySettings();
        historyManager.reload();
        punishmentPipeline.reload();
        strictness.reload();
        preventionManager.reload();
        movementManager.reload();
        checkManager.reload();
    }

    private void reloadLatencySettings() {
        latencyEnabled = getConfig().getBoolean("latency.enabled", true);
        latencyProbeTicks = Math.max(1, getConfig().getInt("latency.probe-interval-ticks", 20));
        latencySettings = new LatencyTracker.Settings(
            getConfig().getDouble("latency.max-jitter-ms", 50.0D),
            getConfig().getLong("latency.spike-ms", 150L),
            getConfig().getLong("latency.stall-ms", 1500L),
            getConfig().getLong("latency.unstable-hold-ms", 3000L));
    }

    public LatencyTracker.Settings getLatencySettings() {
        return latencySettings;
    }

    /** False while the player's connection is unstable; checks skip evaluation then. Always true when disabled. */
    public boolean isLatencyStable(PlayerData data) {
        return !latencyEnabled || data.getLatency().isStable(System.currentTimeMillis(), latencySettings);
    }

    public ServerLagMonitor getLagMonitor() {
        return lagMonitor;
    }

    public long getCurrentTick() {
        return currentTick;
    }

    public PlayerDataManager getPlayerDataManager() {
        return playerDataManager;
    }

    public CheckManager getCheckManager() {
        return checkManager;
    }

    public ViolationManager getViolationManager() {
        return violationManager;
    }

    public DebugManager getDebugManager() {
        return debugManager;
    }

    public PunishmentPipeline getPunishmentPipeline() {
        return punishmentPipeline;
    }

    public ConfigGuiManager getConfigGuiManager() {
        return configGuiManager;
    }

    public Messages getMessages() {
        return messages;
    }

    public PerformanceProfiler getProfiler() {
        return profiler;
    }

    public DiscordWebhook getDiscordWebhook() {
        return discordWebhook;
    }

    public AlertPreferences getAlertPreferences() {
        return alertPreferences;
    }

    public HistoryManager getHistoryManager() {
        return historyManager;
    }

    public ExemptionManager getExemptionManager() {
        return exemptionManager;
    }

    public AdminNotifier getAdminNotifier() {
        return adminNotifier;
    }

    public PreventionManager getPreventionManager() {
        return preventionManager;
    }

    public Strictness getStrictness() {
        return strictness;
    }

    public FlagFeed getFlagFeed() {
        return flagFeed;
    }

    public MovementManager getMovementManager() {
        return movementManager;
    }

    public PacketEventsBridge getPacketEventsBridge() {
        return packetEventsBridge;
    }
}
