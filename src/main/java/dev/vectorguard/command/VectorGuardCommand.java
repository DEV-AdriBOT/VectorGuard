package dev.vectorguard.command;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.exempt.ExemptionManager;
import dev.vectorguard.i18n.Messages;
import dev.vectorguard.notification.AlertPreferences;
import dev.vectorguard.violation.ViolationState;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import dev.vectorguard.history.EvidenceSnapshot;
import dev.vectorguard.history.HistoryEntry;
import dev.vectorguard.history.HistoryManager;
import dev.vectorguard.history.HistoryPaging;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class VectorGuardCommand implements TabExecutor {
    private final VectorGuardPlugin plugin;

    public VectorGuardCommand(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages msg = plugin.getMessages();

        if (args.length == 0) {
            if (sender.hasPermission("vectorguard.admin")) {
                sender.sendMessage(msg.get("usage", "%label%", label));
            } else if (sender.hasPermission("vectorguard.report")) {
                sender.sendMessage(msg.get("prefix") + "\u00a77Usage: \u00a7f/" + label + " report <player>");
            } else {
                sender.sendMessage(msg.get("no-permission"));
            }
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        // Report and alerts have their own permissions
        if (sub.equals("report")) {
            if (!sender.hasPermission("vectorguard.report")) {
                sender.sendMessage(msg.get("no-permission"));
                return true;
            }
        } else if (sub.equals("alerts")) {
            if (!sender.hasPermission("vectorguard.alert")) {
                sender.sendMessage(msg.get("no-permission"));
                return true;
            }
        } else if (!sender.hasPermission("vectorguard.admin")) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }

        switch (sub) {
            case "reload" -> {
                plugin.reloadPluginConfig();
                sender.sendMessage(msg.get("config-reloaded"));
                return true;
            }
            case "debug" -> {
                if (args.length < 2) {
                    sender.sendMessage(msg.get("usage", "%label%", label));
                    return true;
                }

                // "/vg debug *" toggles debug for ALL players
                if (args[1].equals("*")) {
                    boolean all = plugin.getDebugManager().toggleDebugAll();
                    sender.sendMessage(msg.get("prefix") + (all
                        ? "&aDebug enabled for ALL players. Check console for output."
                        : "&7Debug for all players disabled.").replace("&a", "\u00a7a").replace("&7", "\u00a77"));
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(msg.get("player-not-found"));
                    return true;
                }

                boolean enabled = plugin.getDebugManager().toggleDebug(target);
                sender.sendMessage(msg.get(enabled ? "debug-enabled" : "debug-disabled",
                    "%player%", target.getName()));
                return true;
            }
            case "vl" -> {
                if (args.length < 2) {
                    sender.sendMessage(msg.get("usage", "%label%", label));
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(msg.get("player-not-found"));
                    return true;
                }

                Map<String, ViolationState> states = plugin.getViolationManager().getStates(target.getUniqueId());
                if (states.isEmpty()) {
                    sender.sendMessage(msg.get("no-violations", "%player%", target.getName()));
                    return true;
                }

                sender.sendMessage(msg.get("violations-header", "%player%", target.getName()));
                for (Map.Entry<String, ViolationState> entry : states.entrySet()) {
                    ViolationState state = entry.getValue();
                    sender.sendMessage(msg.get("violation-entry",
                        "%check%", entry.getKey(),
                        "%vl%", Messages.fmt(state.getViolationLevel()),
                        "%buffer%", Messages.fmt(state.getBuffer())));
                }
                return true;
            }
            case "gui" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(msg.get("player-only"));
                    return true;
                }

                plugin.getConfigGuiManager().openMain(player);
                return true;
            }
            case "profile" -> {
                int seconds = 10;
                if (args.length >= 2) {
                    try {
                        seconds = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                seconds = Math.max(1, Math.min(120, seconds));

                if (plugin.getProfiler().isActive() || plugin.getProfiler().hasData()) {
                    // Read stats BEFORE summarize(), which clears them
                    double avgMs = plugin.getProfiler().getAvgMs();
                    double maxMs = plugin.getProfiler().getMaxMs();
                    double checksPerTick = plugin.getProfiler().getChecksPerTick();
                    String result = plugin.getProfiler().summarize();
                    sender.sendMessage(msg.get("profiling-result",
                        "%avg%", Messages.fmt(avgMs),
                        "%max%", Messages.fmt(maxMs),
                        "%checks%", Messages.fmt(checksPerTick)));
                    sender.sendMessage(result);
                } else {
                    plugin.getProfiler().start(seconds);
                    sender.sendMessage(msg.get("profiling-start", "%seconds%", String.valueOf(seconds)));
                }
                return true;
            }
            case "report" -> {
                if (args.length < 2) {
                    sender.sendMessage(msg.get("usage", "%label%", label));
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(msg.get("player-not-found"));
                    return true;
                }

                sendThreatReport(sender, target);
                return true;
            }
            case "alerts" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(msg.get("player-only"));
                    return true;
                }
                handleAlerts(player, label, args);
                return true;
            }
            case "exempt" -> {
                handleExempt(sender, label, args);
                return true;
            }
            case "top" -> {
                int count = 10;
                if (args.length >= 2) {
                    try {
                        count = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                sendTop(sender, Math.max(1, Math.min(50, count)));
                return true;
            }
            case "history" -> {
                if (args.length < 2) {
                    sender.sendMessage(msg.get("history-usage", "%label%", label));
                    return true;
                }
                handleHistory(sender, label, args[1], args.length >= 3 ? args[2] : "1");
                return true;
            }
            default -> {
                sender.sendMessage(msg.get("unknown-subcommand"));
                return true;
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean isAdmin = sender.hasPermission("vectorguard.admin");
        boolean canReport = sender.hasPermission("vectorguard.report");

        if (!isAdmin && !canReport && !sender.hasPermission("vectorguard.alert")) {
            return Collections.emptyList();
        }

        boolean canAlert = sender.hasPermission("vectorguard.alert");

        if (args.length == 1) {
            List<String> subs = new ArrayList<>();
            if (isAdmin) {
                subs.addAll(List.of("reload", "debug", "vl", "gui", "profile", "report", "history", "exempt", "top"));
            } else if (canReport) {
                subs.add("report");
            }
            if (canAlert) {
                subs.add("alerts");
            }
            return filter(subs, args[0]);
        }

        if (canAlert && args[0].equalsIgnoreCase("alerts")) {
            if (args.length == 2) {
                return filter(List.of("on", "off", "min"), args[1]);
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("min")) {
                return filter(List.of("0", "2.5", "5", "10"), args[2]);
            }
            return Collections.emptyList();
        }

        if (isAdmin && args.length == 2 && args[0].equalsIgnoreCase("top")) {
            return filter(List.of("5", "10", "20"), args[1]);
        }

        if (isAdmin && args[0].equalsIgnoreCase("exempt")) {
            if (args.length == 2) {
                List<String> options = new ArrayList<>(List.of("remove", "list"));
                for (Player online : Bukkit.getOnlinePlayers()) {
                    options.add(online.getName());
                }
                return filter(options, args[1]);
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("remove")) {
                List<String> names = new ArrayList<>();
                for (ExemptionManager.ManualExemption exemption : plugin.getExemptionManager().activeManual().values()) {
                    names.add(exemption.name());
                }
                return filter(names, args[2]);
            }
            if (args.length == 3 && !args[1].equalsIgnoreCase("list")) {
                return filter(List.of("5", "10", "30", "60"), args[2]);
            }
            return Collections.emptyList();
        }

        if (isAdmin && args.length == 2 && args[0].equalsIgnoreCase("history")) {
            Set<String> names = new LinkedHashSet<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                names.add(online.getName());
            }
            names.addAll(plugin.getHistoryManager().knownNames());
            return filter(names, args[1]);
        }

        if (isAdmin && args.length == 3 && args[0].equalsIgnoreCase("history")) {
            return filter(List.of("1", "2", "3", "#"), args[2]);
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("debug")
            || args[0].equalsIgnoreCase("vl")
            || args[0].equalsIgnoreCase("report"))) {
            List<String> names = new ArrayList<>();
            if (args[0].equalsIgnoreCase("debug")) {
                names.add("*");
            }
            for (Player online : Bukkit.getOnlinePlayers()) {
                names.add(online.getName());
            }
            return names;
        }

        return Collections.emptyList();
    }

    private static List<String> filter(Iterable<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                out.add(option);
            }
        }
        return out;
    }

    private void sendTop(CommandSender sender, int count) {
        Messages msg = plugin.getMessages();
        List<Map.Entry<Player, Double>> ranked = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            double score = plugin.getAdminNotifier().computeThreatScore(online.getUniqueId());
            if (score > 0.0) {
                ranked.add(Map.entry(online, score));
            }
        }
        if (ranked.isEmpty()) {
            sender.sendMessage(msg.get("top-empty"));
            return;
        }

        ranked.sort(Map.Entry.<Player, Double>comparingByValue().reversed());
        sender.sendMessage(msg.get("top-header", "%count%", String.valueOf(Math.min(count, ranked.size()))));
        for (int i = 0; i < Math.min(count, ranked.size()); i++) {
            Player player = ranked.get(i).getKey();
            double total = 0.0;
            for (ViolationState state : plugin.getViolationManager().getStates(player.getUniqueId()).values()) {
                total += state.getViolationLevel();
            }
            sender.sendMessage(msg.get("top-entry",
                "%rank%", String.valueOf(i + 1),
                "%player%", player.getName(),
                "%score%", String.format(Locale.ROOT, "%.0f", ranked.get(i).getValue()),
                "%vl%", Messages.fmt(total),
                "%ping%", String.valueOf(player.getPing())));
        }
    }

    private void handleExempt(CommandSender sender, String label, String[] args) {
        Messages msg = plugin.getMessages();
        ExemptionManager exemptions = plugin.getExemptionManager();
        if (args.length < 2) {
            sender.sendMessage(msg.get("exempt-usage", "%label%", label));
            return;
        }

        if (args[1].equalsIgnoreCase("list")) {
            Map<UUID, ExemptionManager.ManualExemption> active = exemptions.activeManual();
            if (active.isEmpty()) {
                sender.sendMessage(msg.get("exempt-list-empty"));
                return;
            }
            sender.sendMessage(msg.get("exempt-list-header", "%count%", String.valueOf(active.size())));
            long now = System.currentTimeMillis();
            for (ExemptionManager.ManualExemption exemption : active.values()) {
                sender.sendMessage(msg.get("exempt-list-entry",
                    "%player%", exemption.name(),
                    "%remaining%", formatDuration(exemption.untilMillis() - now)));
            }
            return;
        }

        if (args[1].equalsIgnoreCase("remove")) {
            if (args.length < 3) {
                sender.sendMessage(msg.get("exempt-usage", "%label%", label));
                return;
            }
            UUID target = findExempted(args[2]);
            if (target != null && exemptions.revoke(target)) {
                sender.sendMessage(msg.get("exempt-removed", "%player%", args[2]));
            } else {
                sender.sendMessage(msg.get("exempt-not-found", "%player%", args[2]));
            }
            return;
        }

        double minutes = 10;
        if (args.length >= 3) {
            try {
                minutes = Double.parseDouble(args[2]);
            } catch (NumberFormatException e) {
                minutes = -1;
            }
        }
        if (!(minutes > 0) || minutes > 7 * 24 * 60) {
            sender.sendMessage(msg.get("exempt-usage", "%label%", label));
            return;
        }

        Player online = Bukkit.getPlayerExact(args[1]);
        OfflinePlayer target = online != null ? online : Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null) {
            sender.sendMessage(msg.get("player-not-found"));
            return;
        }
        String name = target.getName() != null ? target.getName() : args[1];
        long duration = (long) (minutes * 60_000L);
        exemptions.grant(target.getUniqueId(), name, duration);
        sender.sendMessage(msg.get("exempt-granted", "%player%", name, "%duration%", formatDuration(duration)));
    }

    private UUID findExempted(String name) {
        for (Map.Entry<UUID, ExemptionManager.ManualExemption> entry : plugin.getExemptionManager().activeManual().entrySet()) {
            if (entry.getValue().name().equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        return null;
    }

    static String formatDuration(long millis) {
        long seconds = Math.max(0L, (millis + 999L) / 1000L);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + secs + "s";
        }
        return secs + "s";
    }

    private void handleAlerts(Player player, String label, String[] args) {
        Messages msg = plugin.getMessages();
        AlertPreferences prefs = plugin.getAlertPreferences();

        if (args.length >= 2) {
            switch (args[1].toLowerCase(Locale.ROOT)) {
                case "on" -> prefs.setMuted(player.getUniqueId(), false);
                case "off" -> prefs.setMuted(player.getUniqueId(), true);
                case "min" -> {
                    double minVl;
                    try {
                        minVl = args.length >= 3 ? Double.parseDouble(args[2]) : -1;
                    } catch (NumberFormatException e) {
                        minVl = -1;
                    }
                    if (minVl < 0 || Double.isNaN(minVl) || Double.isInfinite(minVl)) {
                        player.sendMessage(msg.get("alerts-usage", "%label%", label));
                        return;
                    }
                    prefs.setMinVl(player.getUniqueId(), minVl);
                }
                default -> {
                    player.sendMessage(msg.get("alerts-usage", "%label%", label));
                    return;
                }
            }
        }

        AlertPreferences.Preference preference = prefs.get(player.getUniqueId());
        player.sendMessage(msg.get(preference.muted() ? "alerts-off" : "alerts-on",
            "%min%", Messages.fmt(preference.minVl())));
    }

    /** {@code selector} is a page number, or {@code #n} for one entry with its details. */
    private void handleHistory(CommandSender sender, String label, String name, String selector) {
        Messages msg = plugin.getMessages();
        boolean single = selector.startsWith("#");
        int number;
        try {
            number = Integer.parseInt(single ? selector.substring(1) : selector);
        } catch (NumberFormatException e) {
            sender.sendMessage(msg.get("history-usage", "%label%", label));
            return;
        }

        plugin.getHistoryManager().query(name, lookup -> {
            if (lookup == null || lookup.entries().isEmpty()) {
                sender.sendMessage(msg.get("history-empty", "%player%", name));
                return;
            }
            if (single) {
                sendHistoryEntry(sender, lookup, number);
            } else {
                sendHistoryPage(sender, label, lookup, number);
            }
        });
    }

    private void sendHistoryPage(CommandSender sender, String label, HistoryManager.Lookup lookup, int page) {
        Messages msg = plugin.getMessages();
        int pageSize = plugin.getHistoryManager().getPageSize();
        int pages = HistoryPaging.pageCount(lookup.entries().size(), pageSize);
        int current = HistoryPaging.clamp(page, lookup.entries().size(), pageSize);

        sender.sendMessage(msg.get("history-header",
            "%player%", lookup.name(),
            "%page%", String.valueOf(current),
            "%pages%", String.valueOf(pages),
            "%total%", String.valueOf(lookup.entries().size())));

        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        for (HistoryEntry entry : HistoryPaging.page(lookup.entries(), current, pageSize)) {
            sender.sendMessage(msg.get("history-entry",
                "%id%", String.valueOf(entry.line()),
                "%time%", format.format(new Date(entry.time())),
                "%check%", entry.check(),
                "%vl%", Messages.fmt(entry.vl()),
                "%evidence%", Messages.fmt(entry.evidence()),
                "%ping%", String.valueOf(entry.ping())));
        }

        if (current < pages) {
            sender.sendMessage(msg.get("history-next",
                "%label%", label, "%player%", lookup.name(), "%next%", String.valueOf(current + 1)));
        }
    }

    private void sendHistoryEntry(CommandSender sender, HistoryManager.Lookup lookup, int id) {
        Messages msg = plugin.getMessages();
        HistoryEntry found = null;
        for (HistoryEntry entry : lookup.entries()) {
            if (entry.line() == id) {
                found = entry;
                break;
            }
        }
        if (found == null) {
            sender.sendMessage(msg.get("history-entry-not-found", "%player%", lookup.name(), "%id%", String.valueOf(id)));
            return;
        }

        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        sender.sendMessage(msg.get("history-detail-header", "%player%", found.name(), "%id%", String.valueOf(id)));
        sendDetail(sender, "time", format.format(new Date(found.time())));
        sendDetail(sender, "check", found.check());
        sendDetail(sender, "vl", Messages.fmt(found.vl()));
        sendDetail(sender, "evidence", Messages.fmt(found.evidence()));
        sendDetail(sender, "ping", found.ping() + "ms");
        sendDetail(sender, "details", found.details());
        sendSnapshot(sender, found.snapshot());
    }

    private void sendDetail(CommandSender sender, String key, String value) {
        sender.sendMessage(plugin.getMessages().get("history-detail-line", "%key%", key, "%value%", value));
    }

    private void sendSnapshot(CommandSender sender, String snapshot) {
        Messages msg = plugin.getMessages();
        EvidenceSnapshot.Parsed parsed = EvidenceSnapshot.parse(snapshot);
        if (parsed.rotations().isEmpty() && parsed.positions().isEmpty()) {
            sender.sendMessage(msg.get("history-snapshot-none"));
            return;
        }

        EvidenceSnapshot.Summary summary = EvidenceSnapshot.summarize(parsed);
        sender.sendMessage(msg.get("history-snapshot-rotations",
            "%count%", String.valueOf(summary.rotations()),
            "%maxyaw%", Messages.fmt(summary.maxYaw()),
            "%meanyaw%", Messages.fmt(summary.meanYaw()),
            "%maxpitch%", Messages.fmt(summary.maxPitch())));
        List<String> cells = new ArrayList<>();
        for (EvidenceSnapshot.Rotation rotation : parsed.rotations()) {
            cells.add(String.format(Locale.ROOT, "-%d:%.1f/%.1f", rotation.age(), rotation.deltaYaw(), rotation.deltaPitch()));
        }
        sendRows(sender, cells);

        sender.sendMessage(msg.get("history-snapshot-positions",
            "%count%", String.valueOf(summary.positions()),
            "%air%", String.valueOf(summary.airTicks()),
            "%path%", Messages.fmt(summary.horizontalPath())));
        cells.clear();
        for (EvidenceSnapshot.Position position : parsed.positions()) {
            cells.add(String.format(Locale.ROOT, "-%d:%.2f,%.2f,%.2f%s", position.age(),
                position.dx(), position.dy(), position.dz(), position.onGround() ? "g" : ""));
        }
        sendRows(sender, cells);
    }

    private void sendRows(CommandSender sender, List<String> cells) {
        int perRow = 8;
        for (int i = 0; i < cells.size(); i += perRow) {
            sender.sendMessage(plugin.getMessages().get("history-snapshot-row",
                "%values%", String.join(" ", cells.subList(i, Math.min(i + perRow, cells.size())))));
        }
    }

    /**
     * Generates and sends a comprehensive threat report for the specified player.
     */
    private void sendThreatReport(CommandSender sender, Player target) {
        Messages msg = plugin.getMessages();
        String prefix = msg.get("prefix");

        double threatScore = plugin.getAdminNotifier().getThreatScore(target.getUniqueId());

        Map<String, ViolationState> states = plugin.getViolationManager().getStates(target.getUniqueId());

        sender.sendMessage("");
        sender.sendMessage(prefix + "\u00a7b\u00a7l\u2550\u2550 Threat Report: \u00a7f" + target.getName() + " \u00a7b\u00a7l\u2550\u2550");
        sender.sendMessage("");

        // Threat score with bar
        String threatColor = threatScore >= 80 ? "\u00a74" : threatScore >= 50 ? "\u00a7c" : threatScore >= 25 ? "\u00a76" : "\u00a7a";
        String bar = buildBar(threatScore, 20);
        sender.sendMessage(prefix + "\u00a77Threat Score: " + threatColor + String.format(Locale.ROOT, "%.0f%%", threatScore) + " " + bar);
        sender.sendMessage("");

        // Player info
        sender.sendMessage(prefix + "\u00a77UUID: \u00a7f" + target.getUniqueId());
        sender.sendMessage(prefix + "\u00a77Ping: \u00a7f" + target.getPing() + "ms");
        sender.sendMessage(prefix + "\u00a77Gamemode: \u00a7f" + target.getGameMode().name());

        // Session info
        dev.vectorguard.data.PlayerData data = plugin.getPlayerDataManager().get(target.getUniqueId());
        if (data != null) {
            long sessionTicks = data.getSessionTicks(plugin.getCurrentTick());
            sender.sendMessage(prefix + "\u00a77Session: \u00a7f" + (sessionTicks / 20) + "s (" + sessionTicks + " ticks)");
            sender.sendMessage(prefix + "\u00a77Total Attacks: \u00a7f" + data.getTotalAttacks());
            sender.sendMessage(prefix + "\u00a77Totem Pops: \u00a7f" + data.getTotemPops());
        }

        sender.sendMessage("");

        // Violation breakdown
        if (states.isEmpty()) {
            sender.sendMessage(prefix + "\u00a7aNo active violations.");
        } else {
            sender.sendMessage(prefix + "\u00a77Active Violations:");
            for (Map.Entry<String, ViolationState> entry : states.entrySet()) {
                ViolationState state = entry.getValue();
                double vl = state.getViolationLevel();
                if (vl < 0.1) continue;

                String vlColor = vl >= 12 ? "\u00a74" : vl >= 6 ? "\u00a7c" : vl >= 2.5 ? "\u00a76" : "\u00a7e";
                sender.sendMessage(prefix + "  \u00a78\u2022 \u00a7f" + entry.getKey()
                    + " \u00a77VL=" + vlColor + Messages.fmt(vl)
                    + " \u00a77Buf=\u00a7e" + Messages.fmt(state.getBuffer()));
            }
        }

        sender.sendMessage("");
        sender.sendMessage(prefix + "\u00a7b\u00a7l\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550");
    }

    /**
     * Builds a visual progress bar (0-100%).
     */
    private static String buildBar(double percentage, int barLen) {
        int filled = (int) Math.round(percentage / 100.0 * barLen);
        filled = Math.max(0, Math.min(barLen, filled));

        StringBuilder sb = new StringBuilder("\u00a78[");
        for (int i = 0; i < barLen; i++) {
            if (i < filled) {
                if (percentage >= 80) sb.append("\u00a74");
                else if (percentage >= 50) sb.append("\u00a7c");
                else if (percentage >= 25) sb.append("\u00a76");
                else sb.append("\u00a7a");
                sb.append("|");
            } else {
                sb.append("\u00a77|");
            }
        }
        sb.append("\u00a78]");
        return sb.toString();
    }
}
