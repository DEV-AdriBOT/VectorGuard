package dev.vectorguard.punish;

import dev.vectorguard.VectorGuardPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-group strictness. Each profile in {@code strictness.profiles} applies to players with
 * {@code vectorguard.strictness.<name>} (give it to a LuckPerms group); the first matching profile in
 * the list wins, everyone else uses the default profile.
 *
 * A profile scales three things: the evidence each flag adds, the VLs at which alerts, setbacks and
 * punishments happen, and the movement engine's offset threshold.
 */
public final class Strictness {
    public static final String PERMISSION_PREFIX = "vectorguard.strictness.";
    private static final long CACHE_MILLIS = 1000L;

    /**
     * @param evidenceMultiplier evidence per flag (above 1 = VL rises faster)
     * @param thresholdMultiplier alert, setback and punish VLs (below 1 = acts sooner)
     * @param movementMultiplier movement offset threshold (below 1 = less tolerance)
     */
    public record Profile(String name, double evidenceMultiplier, double thresholdMultiplier, double movementMultiplier) {
        public static final Profile DEFAULT = new Profile("default", 1.0D, 1.0D, 1.0D);
    }

    private record Cached(long atMillis, Profile profile) {
    }

    private final VectorGuardPlugin plugin;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();
    private volatile List<Profile> profiles = List.of();

    public Strictness(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        List<Profile> loaded = new ArrayList<>();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("strictness.profiles");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                ConfigurationSection profile = section.getConfigurationSection(name);
                if (profile == null) {
                    continue;
                }
                loaded.add(new Profile(name,
                    clamp(profile.getDouble("evidence-multiplier", 1.0D)),
                    clamp(profile.getDouble("vl-threshold-multiplier", 1.0D)),
                    clamp(profile.getDouble("movement-threshold-multiplier", 1.0D))));
                String node = PERMISSION_PREFIX + name;
                if (Bukkit.getPluginManager().getPermission(node) == null) {
                    Bukkit.getPluginManager().addPermission(new Permission(node,
                        "Uses the " + name + " VectorGuard strictness profile", PermissionDefault.FALSE));
                }
            }
        }
        profiles = Collections.unmodifiableList(loaded);
        cache.clear();
    }

    private static double clamp(double value) {
        return Math.max(0.05D, Math.min(20.0D, value));
    }

    public List<Profile> profiles() {
        return profiles;
    }

    /** The player's profile, re-read from permissions at most once a second. */
    public Profile profile(Player player) {
        long now = System.currentTimeMillis();
        Cached cached = cache.get(player.getUniqueId());
        if (cached != null && now - cached.atMillis() < CACHE_MILLIS) {
            return cached.profile();
        }
        Profile resolved = Profile.DEFAULT;
        for (Profile profile : profiles) {
            if (player.hasPermission(PERMISSION_PREFIX + profile.name())) {
                resolved = profile;
                break;
            }
        }
        cache.put(player.getUniqueId(), new Cached(now, resolved));
        return resolved;
    }

    public void forget(UUID uniqueId) {
        cache.remove(uniqueId);
    }
}
