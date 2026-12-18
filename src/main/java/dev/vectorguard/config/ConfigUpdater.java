package dev.vectorguard.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Adds keys that are missing from a server's YAML file using the jar's defaults.
 * Values the server already has are never changed; a backup is written before saving.
 */
public final class ConfigUpdater {
    public static final String VERSION_KEY = "config-version";

    private ConfigUpdater() {
    }

    /**
     * Copies every key of {@code defaults} that {@code target} lacks, with its comments.
     * Returns the top-most added paths. A key whose parent the user replaced with a plain value is left alone.
     */
    public static List<String> merge(ConfigurationSection target, ConfigurationSection defaults) {
        List<String> added = new ArrayList<>();
        for (String path : defaults.getKeys(true)) {
            if (target.contains(path, true) || VERSION_KEY.equals(path)) {
                continue;
            }
            if (!parentIsSection(target, path)) {
                continue;
            }

            if (defaults.isConfigurationSection(path)) {
                target.createSection(path);
            } else {
                target.set(path, defaults.get(path));
            }
            copyComments(target, defaults, path);

            if (added.stream().noneMatch(root -> path.startsWith(root + "."))) {
                added.add(path);
            }
        }
        return added;
    }

    /**
     * Merges the jar defaults into {@code file}. Writes {@code file.<timestamp>.bak} and saves only when
     * something was added or the version changed. Returns the added paths.
     */
    public static List<String> update(File file, InputStream jarDefaults, Logger logger) throws IOException {
        if (!file.exists() || jarDefaults == null) {
            return List.of();
        }

        YamlConfiguration defaults;
        try (InputStreamReader reader = new InputStreamReader(jarDefaults, StandardCharsets.UTF_8)) {
            defaults = YamlConfiguration.loadConfiguration(reader);
        }

        YamlConfiguration current = new YamlConfiguration();
        try {
            current.load(file);
        } catch (InvalidConfigurationException e) {
            // Never overwrite a file the server admin is in the middle of fixing.
            logger.warning(file.getName() + " is not valid YAML, skipping update: " + e.getMessage());
            return List.of();
        }

        int oldVersion = current.getInt(VERSION_KEY, 0);
        int newVersion = defaults.getInt(VERSION_KEY, 0);
        List<String> added = merge(current, defaults);
        boolean versionChanged = defaults.contains(VERSION_KEY) && oldVersion != newVersion;
        if (added.isEmpty() && !versionChanged) {
            return added;
        }

        if (defaults.contains(VERSION_KEY)) {
            current.set(VERSION_KEY, newVersion);
            current.setComments(VERSION_KEY, defaults.getComments(VERSION_KEY));
        }

        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        File backup = new File(file.getParentFile(), file.getName() + "." + stamp + ".bak");
        Files.copy(file.toPath(), backup.toPath());
        current.save(file);

        if (versionChanged) {
            logger.info(file.getName() + ": updated from version " + oldVersion + " to " + newVersion + ".");
        }
        if (!added.isEmpty()) {
            logger.info(file.getName() + ": added " + added.size() + " missing setting(s): " + String.join(", ", added));
        }
        logger.info(file.getName() + ": previous file kept as " + backup.getName());
        return added;
    }

    private static boolean parentIsSection(ConfigurationSection target, String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 || target.isConfigurationSection(path.substring(0, dot));
    }

    private static void copyComments(ConfigurationSection target, ConfigurationSection defaults, String path) {
        List<String> comments = defaults.getComments(path);
        if (!comments.isEmpty()) {
            target.setComments(path, comments);
        }
        List<String> inline = defaults.getInlineComments(path);
        if (!inline.isEmpty()) {
            target.setInlineComments(path, inline);
        }
    }
}
