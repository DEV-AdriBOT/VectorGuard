package dev.vectorguard.notification;

import dev.vectorguard.VectorGuardPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Per-admin alert settings (muted, minimum VL), stored in alerts.yml. */
public final class AlertPreferences {
    /** One admin's settings; admins without an entry get the default. */
    public record Preference(boolean muted, double minVl) {
        public static final Preference DEFAULT = new Preference(false, 0.0D);

        public boolean receives(double vl) {
            return !muted && vl >= minVl;
        }
    }

    private final VectorGuardPlugin plugin;
    private final File file;
    private final Map<UUID, Preference> preferences = new ConcurrentHashMap<>();

    public AlertPreferences(VectorGuardPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "alerts.yml");
    }

    public void load() {
        preferences.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(key);
            if (section == null) continue;
            try {
                preferences.put(UUID.fromString(key),
                    new Preference(section.getBoolean("muted", false), section.getDouble("min-vl", 0.0D)));
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Invalid UUID in alerts.yml: " + key);
            }
        }
    }

    public Preference get(UUID admin) {
        return preferences.getOrDefault(admin, Preference.DEFAULT);
    }

    /** Has the alert permission and has not muted alerts below this VL. */
    public boolean receives(Player admin, double vl) {
        return admin.hasPermission("vectorguard.alert") && get(admin.getUniqueId()).receives(vl);
    }

    public void setMuted(UUID admin, boolean muted) {
        Preference current = get(admin);
        update(admin, new Preference(muted, current.minVl()));
    }

    public void setMinVl(UUID admin, double minVl) {
        Preference current = get(admin);
        update(admin, new Preference(current.muted(), Math.max(0.0D, minVl)));
    }

    private void update(UUID admin, Preference preference) {
        if (preference.equals(Preference.DEFAULT)) {
            preferences.remove(admin);
        } else {
            preferences.put(admin, preference);
        }
        save();
    }

    /** Serialized on the main thread, written off it. */
    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Preference> entry : preferences.entrySet()) {
            yaml.set(entry.getKey() + ".muted", entry.getValue().muted());
            yaml.set(entry.getKey() + ".min-vl", entry.getValue().minVl());
        }
        String text = yaml.saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(text));
    }

    private synchronized void write(String text) {
        try {
            File temp = new File(file.getParentFile(), file.getName() + ".tmp");
            Files.writeString(temp.toPath(), text, StandardCharsets.UTF_8);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not save alerts.yml: " + e.getMessage(), e);
        }
    }
}
