package dev.vectorguard.punish;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * VL stages and punish commands for one check: values from {@code checks.<category>.<id>.punishments}
 * override the global {@code punishments.*} keys one by one.
 */
public record PunishmentSettings(double alertVl, double setbackVl, double punishVl, List<String> commands) {
    public static final String DEFAULT_COMMAND = "kick %player% Unfair combat behavior detected by VectorGuard.";

    public static PunishmentSettings resolve(ConfigurationSection global, ConfigurationSection perCheck) {
        double alert = number(perCheck, global, "alert-vl", 5.0D);
        double setback = number(perCheck, global, "setback-vl", 9.0D);
        double punish = number(perCheck, global, "punish-vl", 15.0D);

        List<String> commands = perCheck != null && perCheck.contains("punish-command") ? commands(perCheck) : null;
        if (commands == null) {
            commands = global != null && global.contains("punish-command") ? commands(global) : List.of(DEFAULT_COMMAND);
        }
        return new PunishmentSettings(alert, setback, punish, commands);
    }

    /** Commands with %player%, %check% and %vl% filled in. */
    public List<String> render(String player, String check, double vl) {
        String formattedVl = String.format(Locale.ROOT, "%.2f", vl);
        List<String> out = new ArrayList<>(commands.size());
        for (String command : commands) {
            out.add(command.replace("%player%", player).replace("%check%", check).replace("%vl%", formattedVl));
        }
        return out;
    }

    private static double number(ConfigurationSection perCheck, ConfigurationSection global, String key, double fallback) {
        if (perCheck != null && perCheck.contains(key)) {
            return perCheck.getDouble(key);
        }
        return global != null ? global.getDouble(key, fallback) : fallback;
    }

    /** A single string or a list; blank entries and a leading slash are dropped. */
    private static List<String> commands(ConfigurationSection section) {
        List<String> raw = section.isList("punish-command")
            ? section.getStringList("punish-command")
            : List.of(section.getString("punish-command", ""));
        List<String> out = new ArrayList<>();
        for (String command : raw) {
            String trimmed = command.trim();
            if (trimmed.startsWith("/")) {
                trimmed = trimmed.substring(1);
            }
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }
}
