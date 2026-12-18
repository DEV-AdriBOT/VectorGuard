package dev.vectorguard.i18n;

import dev.vectorguard.VectorGuardPlugin;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;

/**
 * Internationalization / configurable message manager.
 * Messages are loaded from {@code messages.yml} with fallback defaults.
 * Supports {@code &} color codes and {@code %variable%} placeholders.
 */
public final class Messages {
    private static final Map<String, String> DEFAULTS = new HashMap<>();

    static {
        DEFAULTS.put("prefix", "&8[&bVectorGuard&8]&r ");
        DEFAULTS.put("no-permission", "%prefix%&cYou do not have permission.");
        DEFAULTS.put("player-only", "%prefix%&cThis command is player-only.");
        DEFAULTS.put("player-not-found", "%prefix%&cPlayer is not online.");
        DEFAULTS.put("config-reloaded", "%prefix%&aConfiguration reloaded.");
        DEFAULTS.put("config-saved", "%prefix%&aConfig saved to disk.");
        DEFAULTS.put("runtime-reloaded", "%prefix%&aRuntime reloaded.");
        DEFAULTS.put("unknown-subcommand", "%prefix%&cUnknown subcommand.");
        DEFAULTS.put("usage", "%prefix%&7Usage: &f/%label% <reload|debug|vl|gui|profile|report|history|alerts|exempt|top>");
        DEFAULTS.put("debug-enabled", "%prefix%&aDebug enabled for &f%player%&a.");
        DEFAULTS.put("debug-disabled", "%prefix%&7Debug disabled for &f%player%&7.");
        DEFAULTS.put("no-violations", "%prefix%&7No violations tracked for &f%player%&7.");
        DEFAULTS.put("violations-header", "%prefix%&7Violations for &f%player%&7:");
        DEFAULTS.put("violation-entry", " &8- &f%check% &7VL=&e%vl% &7Buffer=&e%buffer%");
        DEFAULTS.put("alert", "%prefix%&c%player% &7failed &f%check% &7VL=&e%vl% &8| &7%details%");
        DEFAULTS.put("debug-line", "%prefix%&8[Debug] &f%player% &7%check% &8-> &7%details%");
        DEFAULTS.put("setback-applied", "%prefix%&7Setback applied to &f%player%&7.");
        DEFAULTS.put("plugin-enabled", "&aVectorGuard enabled with &f%count% &acheck(s) on &f%version%&a.");
        DEFAULTS.put("plugin-disabled", "&7VectorGuard disabled.");
        DEFAULTS.put("version-unsupported", "%prefix%&eServer version %version% is outside the tested range.");
        DEFAULTS.put("profiling-start", "%prefix%&aPerformance profiling started for &f%seconds%s&a.");
        DEFAULTS.put("profiling-result", "%prefix%&7Tick avg=&f%avg%&7ms max=&f%max%&7ms checks=&f%checks%&7/tick");
        DEFAULTS.put("gui-edit-hint", "%prefix%&7Edit &f%key% &7in config.yml (not exposed in GUI).");
        DEFAULTS.put("history-usage", "%prefix%&7Usage: &f/%label% history <player> [page|#entry]");
        DEFAULTS.put("history-empty", "%prefix%&7No recorded flags for &f%player%&7.");
        DEFAULTS.put("history-header", "%prefix%&7History of &f%player% &8(&7page &f%page%&7/&f%pages%&7, &f%total% &7flags)");
        DEFAULTS.put("history-entry", " &8#%id% &7%time% &f%check% &7VL=&e%vl% &7ev=&e%evidence% &7ping=&f%ping%ms");
        DEFAULTS.put("history-next", "%prefix%&7Next page: &f/%label% history %player% %next%");
        DEFAULTS.put("history-entry-not-found", "%prefix%&cNo entry #%id% for &f%player%&c.");
        DEFAULTS.put("history-detail-header", "%prefix%&7Flag &f#%id% &7of &f%player%&7:");
        DEFAULTS.put("history-detail-line", " &8- &7%key%: &f%value%");
        DEFAULTS.put("alerts-usage", "%prefix%&7Usage: &f/%label% alerts [on|off|min <vl>]");
        DEFAULTS.put("alerts-on", "%prefix%&7Your alerts are &aon&7, from VL &f%min%&7.");
        DEFAULTS.put("alerts-off", "%prefix%&7Your alerts are &cmuted&7. Use &f/vg alerts on &7to turn them back on.");
        DEFAULTS.put("exempt-usage", "%prefix%&7Usage: &f/%label% exempt <player> [minutes] &7| &f/%label% exempt remove <player> &7| &f/%label% exempt list");
        DEFAULTS.put("exempt-granted", "%prefix%&f%player% &7is exempt from all checks for &f%duration%&7.");
        DEFAULTS.put("exempt-removed", "%prefix%&7Exemption of &f%player% &7removed.");
        DEFAULTS.put("exempt-not-found", "%prefix%&f%player% &7has no active exemption.");
        DEFAULTS.put("exempt-list-empty", "%prefix%&7No active exemptions.");
        DEFAULTS.put("exempt-list-header", "%prefix%&7Active exemptions (&f%count%&7):");
        DEFAULTS.put("exempt-list-entry", " &8- &f%player% &7expires in &f%remaining%");
        DEFAULTS.put("top-empty", "%prefix%&aNo online player has an active threat score.");
        DEFAULTS.put("top-header", "%prefix%&7Top &f%count% &7online players by threat score:");
        DEFAULTS.put("top-entry", " &8%rank%. &f%player% &7threat=&c%score%% &7totalVL=&e%vl% &7ping=&f%ping%ms");
        DEFAULTS.put("history-snapshot-none", " &8- &7snapshot: &8none");
        DEFAULTS.put("history-snapshot-rotations", " &8- &7rotations (&f%count%&7, tick:dYaw/dPitch): max dYaw &f%maxyaw% &7mean &f%meanyaw% &7max dPitch &f%maxpitch%");
        DEFAULTS.put("history-snapshot-positions", " &8- &7positions (&f%count%&7, tick:dx,dy,dz relative to the flag, g=ground): air ticks &f%air% &7path &f%path%");
        DEFAULTS.put("history-snapshot-row", "   &8%values%");
    }

    private final Map<String, String> messages = new HashMap<>();
    private final VectorGuardPlugin plugin;

    public Messages(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        messages.clear();
        messages.putAll(DEFAULTS);

        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            // Write defaults
            plugin.saveResource("messages.yml", false);
        }

        if (file.exists()) {
            FileConfiguration config = YamlConfiguration.loadConfiguration(file);
            for (String key : config.getKeys(false)) {
                messages.put(key, config.getString(key, DEFAULTS.getOrDefault(key, "")));
            }
        }
    }

    /**
     * Get a formatted message with color codes applied.
     */
    public String get(String key) {
        String raw = messages.getOrDefault(key, DEFAULTS.getOrDefault(key, key));
        // Resolve prefix placeholder
        if (raw.contains("%prefix%")) {
            String prefix = messages.getOrDefault("prefix", DEFAULTS.get("prefix"));
            raw = raw.replace("%prefix%", ChatColor.translateAlternateColorCodes('&', prefix));
        }
        return ChatColor.translateAlternateColorCodes('&', raw);
    }

    /**
     * Get a formatted message with placeholders replaced.
     */
    public String get(String key, String... replacements) {
        String msg = get(key);
        for (int i = 0; i < replacements.length - 1; i += 2) {
            msg = msg.replace(replacements[i], replacements[i + 1]);
        }
        return msg;
    }

    /**
     * Format a double to 2 decimal places.
     */
    public static String fmt(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
