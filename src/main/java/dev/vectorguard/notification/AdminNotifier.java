package dev.vectorguard.notification;

import dev.vectorguard.VectorGuardPlugin;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enhanced admin notification system with sound alerts and clickable
 * action buttons in chat. Differentiates VectorGuard from Vulcan with
 * a richer admin experience.
 */
public final class AdminNotifier {
    private final VectorGuardPlugin plugin;
    private final Map<UUID, Double> threatScores = new ConcurrentHashMap<>();

    private boolean soundEnabled;
    private String soundName;
    private float soundVolume;
    private float soundPitch;
    private boolean clickableActions;
    private boolean showThreatScore;

    public AdminNotifier(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        this.soundEnabled = plugin.getConfig().getBoolean("notifications.admin.sound-enabled", true);
        this.soundName = plugin.getConfig().getString("notifications.admin.sound-name", "BLOCK_NOTE_BLOCK_PLING");
        this.soundVolume = (float) plugin.getConfig().getDouble("notifications.admin.sound-volume", 0.8);
        this.soundPitch = (float) plugin.getConfig().getDouble("notifications.admin.sound-pitch", 1.5);
        this.clickableActions = plugin.getConfig().getBoolean("notifications.admin.clickable-actions", true);
        this.showThreatScore = plugin.getConfig().getBoolean("notifications.admin.show-threat-score", true);
    }

    /**
     * Sends an enhanced alert to all online admins with sound and clickable actions.
     */
    public void notifyAdmins(Player suspect, String checkName, double vl, String details) {
        // Update threat score
        updateThreatScore(suspect.getUniqueId(), vl);
        double threat = getThreatScore(suspect.getUniqueId());

        Sound alertSound = null;
        if (soundEnabled) {
            try {
                alertSound = Sound.valueOf(soundName);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("[AdminNotifier] Invalid sound: " + soundName);
            }
        }

        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (!plugin.getAlertPreferences().receives(admin, vl)) continue;

            // Play alert sound
            if (alertSound != null) {
                admin.playSound(admin.getLocation(), alertSound, soundVolume, soundPitch);
            }

            if (clickableActions) {
                sendRichAlert(admin, suspect, checkName, vl, threat, details);
            }
            // Standard text alert is already sent by PunishmentPipeline
        }
    }

    /**
     * Sends a rich chat alert with hover info and clickable action buttons.
     */
    private void sendRichAlert(Player admin, Player suspect, String checkName, double vl, double threat, String details) {
        ComponentBuilder builder = new ComponentBuilder("");

        // Threat indicator
        ChatColor threatColor = threat >= 80 ? ChatColor.DARK_RED
            : threat >= 50 ? ChatColor.RED
            : threat >= 25 ? ChatColor.GOLD : ChatColor.YELLOW;
        if (showThreatScore) {
            TextComponent threatComp = new TextComponent(String.format(Locale.ROOT, " [Threat: %.0f%%]", threat));
            threatComp.setColor(threatColor);
            builder.append(threatComp);
        }

        // Action buttons
        builder.append(" ");

        // [TP] button — teleport to suspect
        TextComponent tpButton = new TextComponent("[TP]");
        tpButton.setColor(ChatColor.AQUA);
        tpButton.setBold(true);
        tpButton.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
            "/tp " + admin.getName() + " " + suspect.getName()));
        tpButton.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text("§7Click to teleport to §f" + suspect.getName())));
        builder.append(tpButton);
        builder.append(" ");

        // [VL] button — show violations
        TextComponent vlButton = new TextComponent("[VL]");
        vlButton.setColor(ChatColor.YELLOW);
        vlButton.setBold(true);
        vlButton.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
            "/vg vl " + suspect.getName()));
        vlButton.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text("§7Click to view violations for §f" + suspect.getName())));
        builder.append(vlButton);
        builder.append(" ");

        // [DEBUG] button — toggle debug for this player
        TextComponent debugButton = new TextComponent("[DBG]");
        debugButton.setColor(ChatColor.LIGHT_PURPLE);
        debugButton.setBold(true);
        debugButton.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
            "/vg debug " + suspect.getName()));
        debugButton.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text("§7Click to toggle debug for §f" + suspect.getName())));
        builder.append(debugButton);
        builder.append(" ");

        // [REPORT] button — generate report
        TextComponent reportButton = new TextComponent("[RPT]");
        reportButton.setColor(ChatColor.RED);
        reportButton.setBold(true);
        reportButton.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
            "/vg report " + suspect.getName()));
        reportButton.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text("§7Click to generate threat report for §f" + suspect.getName())));
        builder.append(reportButton);

        BaseComponent[] components = builder.create();
        admin.spigot().sendMessage(components);
    }

    /**
     * Updates the composite threat score for a player.
     * Threat score is a 0-100 value combining active VLs across all checks.
     */
    public void updateThreatScore(UUID playerId, double latestVl) {
        threatScores.put(playerId, computeThreatScore(playerId));
    }

    /** Current score from live violation levels, without waiting for the next alert. */
    public double computeThreatScore(UUID playerId) {
        Map<String, dev.vectorguard.violation.ViolationState> states =
            plugin.getViolationManager().getStates(playerId);
        List<Double> levels = new ArrayList<>(states.size());
        for (dev.vectorguard.violation.ViolationState state : states.values()) {
            levels.add(state.getViolationLevel());
        }
        return threatScore(levels);
    }

    /**
     * Composite 0-100 score: VLs above 0.5 count three times their value,
     * and violations across several checks add 5 per active check.
     */
    public static double threatScore(Collection<Double> violationLevels) {
        double totalVl = 0;
        int activeChecks = 0;
        for (double vl : violationLevels) {
            if (vl > 0.5) {
                totalVl += vl;
                activeChecks++;
            }
        }
        double multiCheckBonus = activeChecks > 1 ? activeChecks * 5.0 : 0;
        return Math.min(100.0, (totalVl * 3.0) + multiCheckBonus);
    }

    public double getThreatScore(UUID playerId) {
        return threatScores.getOrDefault(playerId, 0.0);
    }

    public void clearPlayer(UUID playerId) {
        threatScores.remove(playerId);
    }
}
