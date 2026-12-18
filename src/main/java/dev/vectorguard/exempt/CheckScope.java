package dev.vectorguard.exempt;

import org.bukkit.configuration.ConfigurationSection;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Worlds and gamemodes a check runs in. A check's own {@code worlds} or {@code gamemodes}
 * replaces the global one of the same name.
 *
 * @param includeWorlds true when {@code worlds} lists the only worlds to check, false when it lists worlds to skip
 * @param gamemodes     gamemodes to check; empty means all
 */
public record CheckScope(boolean includeWorlds, Set<String> worlds, Set<String> gamemodes) {
    public static final CheckScope EVERYWHERE = new CheckScope(false, Set.of(), Set.of());

    public boolean allows(String world, String gamemode) {
        boolean listed = worlds.contains(world.toLowerCase(Locale.ROOT));
        if (includeWorlds != listed) {
            return false;
        }
        return gamemodes.isEmpty() || gamemodes.contains(gamemode.toUpperCase(Locale.ROOT));
    }

    public static CheckScope resolve(ConfigurationSection root, ConfigurationSection check) {
        ConfigurationSection worldSource = check != null && check.contains("worlds") ? check : root;
        ConfigurationSection modeSource = check != null && check.contains("gamemodes") ? check : root;

        boolean include = false;
        Set<String> worlds = new HashSet<>();
        if (worldSource != null) {
            if (worldSource.isConfigurationSection("worlds")) {
                include = "include".equalsIgnoreCase(worldSource.getString("worlds.mode", "exclude"));
                worlds = lower(worldSource.getStringList("worlds.list"));
            } else if (worldSource.isList("worlds")) {
                // A bare list is read as worlds to skip
                worlds = lower(worldSource.getStringList("worlds"));
            }
        }

        Set<String> gamemodes = new HashSet<>();
        if (modeSource != null) {
            for (String mode : modeSource.getStringList("gamemodes")) {
                gamemodes.add(mode.trim().toUpperCase(Locale.ROOT));
            }
        }
        return new CheckScope(include, worlds, gamemodes);
    }

    private static Set<String> lower(List<String> values) {
        Set<String> out = new HashSet<>();
        for (String value : values) {
            out.add(value.trim().toLowerCase(Locale.ROOT));
        }
        return out;
    }
}
