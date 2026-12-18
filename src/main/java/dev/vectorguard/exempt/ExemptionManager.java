package dev.vectorguard.exempt;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central gate every check passes through: bypass permissions, short exemptions after
 * join/teleport/respawn/world and gamemode changes, a pause while the server TPS is low,
 * and the worlds and gamemodes each check runs in.
 */
public final class ExemptionManager implements Listener {
    private static final long BYPASS_CACHE_TICKS = 20L;

    private record BypassCache(long tick, boolean all, Set<String> checks) {
    }

    /** A staff-granted exemption from every check, kept across relogs until it expires. */
    public record ManualExemption(String name, long untilMillis) {
    }

    private final VectorGuardPlugin plugin;
    private final Set<UUID> bedrock = ConcurrentHashMap.newKeySet();
    private java.util.function.Predicate<UUID> bedrockDetector = id -> false;
    private final Map<UUID, Long> eventExemptUntil = new ConcurrentHashMap<>();
    private final Map<UUID, BypassCache> bypassCache = new ConcurrentHashMap<>();
    private final Map<String, CheckScope> scopes = new ConcurrentHashMap<>();
    private final Map<UUID, ManualExemption> manual = new ConcurrentHashMap<>();

    private ExemptionRules.Settings settings = new ExemptionRules.Settings(true, 3000L, 1000L, 2000L, 2000L, 1000L, 17.0D);
    private volatile boolean pausedByTps;

    public ExemptionManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        String root = "exemptions.";
        settings = new ExemptionRules.Settings(
            plugin.getConfig().getBoolean(root + "bypass-permission", true),
            plugin.getConfig().getLong(root + "join-ms", 3000L),
            plugin.getConfig().getLong(root + "teleport-ms", 1000L),
            plugin.getConfig().getLong(root + "respawn-ms", 2000L),
            plugin.getConfig().getLong(root + "world-change-ms", 2000L),
            plugin.getConfig().getLong(root + "gamemode-change-ms", 1000L),
            plugin.getConfig().getDouble(root + "min-tps", 17.0D));
        bypassCache.clear();
        scopes.clear();
        bedrockDetector = plugin.getConfig().getBoolean(root + "bedrock-bypass", true)
            ? BedrockDetector.discover(plugin.getLogger()) : id -> false;
        bedrock.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            identify(player);
        }
    }

    private void identify(Player player) {
        UUID id = player.getUniqueId();
        if (bedrockDetector.test(id)) {
            bedrock.add(id);
            plugin.getMovementManager().reset(player);
        } else {
            bedrock.remove(id);
        }
    }

    public boolean bypassesBedrock(Player player) {
        return bedrock.contains(player.getUniqueId());
    }

    /** Undeclared permissions default to op, so every per-check node is registered as default false. */
    public void registerPermissions(Iterable<Check> checks) {
        for (Check check : checks) {
            String node = ExemptionRules.BYPASS_PERMISSION + "." + check.getId();
            if (Bukkit.getPluginManager().getPermission(node) == null) {
                Bukkit.getPluginManager().addPermission(new Permission(node,
                    "Bypass the " + check.getDisplayName() + " check", PermissionDefault.FALSE));
            }
        }
    }

    public void tick() {
        pausedByTps = ExemptionRules.isPausedByTps(plugin.getLagMonitor().getTps(), settings.minTps());
    }

    public boolean isExempt(Player player, Check check) {
        if (bypassesBedrock(player)) {
            return true;
        }
        if (pausedByTps && check.pausesOnLowTps()) {
            return true;
        }

        UUID uniqueId = player.getUniqueId();
        long now = System.currentTimeMillis();
        Long until = eventExemptUntil.get(uniqueId);
        if (until != null && ExemptionRules.isActive(until, now)) {
            return true;
        }

        ManualExemption granted = manual.get(uniqueId);
        if (granted != null) {
            if (ExemptionRules.isActive(granted.untilMillis(), now)) {
                return true;
            }
            manual.remove(uniqueId, granted);
        }

        if (!scopeFor(check).allows(player.getWorld().getName(), player.getGameMode().name())) {
            return true;
        }

        return settings.bypassEnabled() && hasBypass(player, check.getId());
    }

    public CheckScope scopeFor(Check check) {
        return scopes.computeIfAbsent(check.getId(), id -> CheckScope.resolve(
            plugin.getConfig(), plugin.getConfig().getConfigurationSection(check.getConfigPath())));
    }

    /** Replaces any earlier manual exemption for this player. */
    public void grant(UUID uniqueId, String name, long durationMillis) {
        manual.put(uniqueId, new ManualExemption(name, System.currentTimeMillis() + durationMillis));
    }

    public boolean revoke(UUID uniqueId) {
        return manual.remove(uniqueId) != null;
    }

    /** Active manual exemptions; expired ones are dropped on the way. */
    public Map<UUID, ManualExemption> activeManual() {
        long now = System.currentTimeMillis();
        manual.values().removeIf(exemption -> !ExemptionRules.isActive(exemption.untilMillis(), now));
        return Map.copyOf(manual);
    }

    public boolean isPausedByTps() {
        return pausedByTps;
    }

    public void exempt(Player player, ExemptionRules.Event event) {
        long window = settings.windowFor(event);
        long now = System.currentTimeMillis();
        eventExemptUntil.merge(player.getUniqueId(), ExemptionRules.extend(0L, now, window),
            (current, ignored) -> ExemptionRules.extend(current, now, window));
    }

    private boolean hasBypass(Player player, String checkId) {
        long tick = plugin.getCurrentTick();
        BypassCache cache = bypassCache.get(player.getUniqueId());
        if (cache == null || tick - cache.tick() >= BYPASS_CACHE_TICKS) {
            boolean all = player.hasPermission(ExemptionRules.BYPASS_PERMISSION);
            Set<String> checks = new HashSet<>();
            if (!all) {
                for (Check check : plugin.getCheckManager().getChecks()) {
                    if (ExemptionRules.bypasses(player::hasPermission, check.getId())) {
                        checks.add(check.getId());
                    }
                }
            }
            cache = new BypassCache(tick, all, checks);
            bypassCache.put(player.getUniqueId(), cache);
        }
        return cache.all() || cache.checks().contains(checkId);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        identify(event.getPlayer());
        exempt(event.getPlayer(), ExemptionRules.Event.JOIN);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        // Our own movement setbacks are tracked exactly by the engine; exempting after them would hand a cheater a free second.
        if (!ExemptionRules.isCombatTeleport(event.getCause().name())
            && !plugin.getMovementManager().isOwnSetback(event.getPlayer())) {
            exempt(event.getPlayer(), ExemptionRules.Event.TELEPORT);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        exempt(event.getPlayer(), ExemptionRules.Event.RESPAWN);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        exempt(event.getPlayer(), ExemptionRules.Event.WORLD_CHANGE);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        exempt(event.getPlayer(), ExemptionRules.Event.GAMEMODE_CHANGE);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        bedrock.remove(event.getPlayer().getUniqueId());
        eventExemptUntil.remove(event.getPlayer().getUniqueId());
        bypassCache.remove(event.getPlayer().getUniqueId());
    }
}
