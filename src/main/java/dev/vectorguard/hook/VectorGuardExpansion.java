package dev.vectorguard.hook;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.violation.ViolationState;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Map;
import java.util.UUID;

/**
 * PlaceholderAPI expansion: {@code %vectorguard_threat%}, {@code %vectorguard_total_vl%} and
 * {@code %vectorguard_vl_<check-id>%}. Only loaded when PlaceholderAPI is installed.
 * Violation levels live in memory, so offline players read as 0.
 */
public final class VectorGuardExpansion extends PlaceholderExpansion {
    private final VectorGuardPlugin plugin;

    public VectorGuardExpansion(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(VectorGuardPlugin plugin) {
        if (new VectorGuardExpansion(plugin).register()) {
            plugin.getLogger().info("Registered PlaceholderAPI placeholders (%vectorguard_...%).");
        }
    }

    @Override
    public String getIdentifier() {
        return "vectorguard";
    }

    @Override
    public String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null) {
            return "";
        }
        UUID uuid = player.getUniqueId();
        Map<String, ViolationState> states = plugin.getViolationManager().getStates(uuid);
        return PlaceholderValues.resolve(params,
            () -> plugin.getAdminNotifier().computeThreatScore(uuid),
            () -> states.values().stream().mapToDouble(ViolationState::getViolationLevel).sum(),
            checkId -> {
                for (Check check : plugin.getCheckManager().getChecks()) {
                    if (check.getId().equalsIgnoreCase(checkId)) {
                        ViolationState state = states.get(check.getId());
                        return state == null ? 0.0D : state.getViolationLevel();
                    }
                }
                return null;
            });
    }
}
