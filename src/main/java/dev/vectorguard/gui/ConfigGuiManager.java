package dev.vectorguard.gui;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.User;
import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.punish.PunishmentSettings;
import dev.vectorguard.util.VersionCompat;
import dev.vectorguard.violation.ViolationState;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The /vg gui menus: a live dashboard, checks by category, per-check and global settings,
 * punishments and a staff view of online players. Every value is edited in place and applied to
 * the running plugin immediately.
 */
public final class ConfigGuiManager implements Listener {
    private static final int SIZE = 54;
    private static final long EXEMPT_MILLIS = 5 * 60 * 1000L;

    /** Config sections editable from the settings menu, with their icon and description. */
    private static final Map<String, Object[]> SETTINGS = new LinkedHashMap<>();

    static {
        SETTINGS.put("movement-engine", new Object[] {Material.FEATHER, "Prediction engine behind the movement checks."});
        SETTINGS.put("exemptions", new Object[] {Material.TOTEM_OF_UNDYING, "Short exemptions after joins, teleports, respawns and lag."});
        SETTINGS.put("latency", new Object[] {Material.CLOCK, "Connection stability probes and limits."});
        SETTINGS.put("worlds", new Object[] {Material.FILLED_MAP, "Worlds the checks run in."});
        SETTINGS.put("history", new Object[] {Material.BOOK, "Violation history kept on disk."});
        SETTINGS.put("logging", new Object[] {Material.OAK_SIGN, "What is printed to the console."});
        SETTINGS.put("notifications", new Object[] {Material.BELL, "Discord webhook and in-game admin alerts."});
        SETTINGS.put("analysis", new Object[] {Material.SPYGLASS, "History sizes used by the combat analytics."});
        SETTINGS.put("strictness", new Object[] {Material.TARGET, "Stricter or more lenient checks per permission group."});
        SETTINGS.put("punishments", new Object[] {Material.ANVIL, "The global punishment ladder, switches and commands."});
        SETTINGS.put("prevention", new Object[] {Material.SHIELD, "Which cheated actions are cancelled, and when."});
        SETTINGS.put("proxy", new Object[] {Material.ENDER_CHEST, "Proxy companion for ViaVersion on Velocity/BungeeCord."});
    }

    private final VectorGuardPlugin plugin;

    public ConfigGuiManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    private Inventory create(GuiType type, Map<Integer, String> slots, String context, int page, String title) {
        VectorGuardGuiHolder holder = new VectorGuardGuiHolder(type, slots, context, page);
        Inventory inventory = Bukkit.createInventory(holder, SIZE, Gui.title(title));
        holder.bindInventory(inventory);
        Gui.frame(inventory);
        return inventory;
    }

    // ================================================================== main dashboard

    public void openMain(Player player) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.MAIN, slots, null, 0, "Dashboard");

        List<Check> checks = plugin.getCheckManager().getChecks();
        long enabled = checks.stream().filter(Check::isEnabled).count();
        double tps = plugin.getLagMonitor().getTps();
        var movement = plugin.getMovementManager();

        List<Component> header = new ArrayList<>();
        header.add(Gui.line("Server", VersionCompat.getVersionString(), Gui.VALUE));
        header.add(Gui.line("TPS", Gui.number(Math.min(20.0D, tps)), Gui.severity(20.0D - tps, 1.0D, 3.0D)));
        header.add(Gui.line("Checks enabled", enabled + " / " + checks.size(), Gui.VALUE));
        header.add(Gui.line("Online", String.valueOf(Bukkit.getOnlinePlayers().size()), Gui.VALUE));
        header.add(Gui.blank());
        header.add(Gui.text("Movement engine", Gui.ACCENT));
        if (movement.isEnabled()) {
            header.add(Gui.line(" Players judged", String.valueOf(movement.trackedCount()), Gui.VALUE));
            header.add(Gui.line(" Cost per packet", Gui.number(movement.averageMicros()) + " µs", Gui.VALUE));
            header.add(Gui.line(" Simulations per packet", Gui.number(movement.averageSimulations()), Gui.VALUE));
            header.add(Gui.line(" Packets predicted", String.valueOf(movement.predictedPackets()), Gui.VALUE));
        } else {
            header.add(Gui.text(" Disabled", Gui.OFF));
        }
        inventory.setItem(Gui.HEADER, Gui.item(Material.SHIELD,
            Gui.name("VectorGuard " + plugin.getDescription().getVersion(), Gui.BRAND), header, true));

        // Check categories
        List<CheckCategory> categories = new ArrayList<>();
        for (CheckCategory category : CheckCategory.values()) {
            if (checks.stream().anyMatch(c -> c.getCategory() == category)) {
                categories.add(category);
            }
        }
        int[] tileSlots = categories.size() <= 3 ? new int[] {20, 22, 24} : new int[] {19, 21, 23, 25};
        for (int i = 0; i < categories.size() && i < tileSlots.length; i++) {
            CheckCategory category = categories.get(i);
            List<Check> inCategory = checks.stream().filter(c -> c.getCategory() == category).toList();
            long on = inCategory.stream().filter(Check::isEnabled).count();
            List<Component> lore = new ArrayList<>();
            lore.add(Gui.line("Enabled", on + " / " + inCategory.size(), on == inCategory.size() ? Gui.ON : Gui.WARN));
            lore.add(Gui.line("Players flagged now", String.valueOf(flaggedPlayers(inCategory)), Gui.VALUE));
            lore.add(Gui.blank());
            lore.add(Gui.hint("Click", "to browse"));
            inventory.setItem(tileSlots[i], Gui.item(CheckInfo.categoryIcon(category.name()),
                Gui.name(Gui.pretty(category.name().toLowerCase(Locale.ROOT)) + " checks", Gui.BRAND), lore));
            slots.put(tileSlots[i], "category:" + category.name());
        }

        // Players
        List<Player> suspects = playersByThreat();
        List<Component> playersLore = new ArrayList<>();
        playersLore.add(Gui.line("Online", String.valueOf(suspects.size()), Gui.VALUE));
        if (!suspects.isEmpty()) {
            Player top = suspects.get(0);
            double threat = plugin.getAdminNotifier().getThreatScore(top.getUniqueId());
            if (threat > 0) {
                playersLore.add(Gui.line("Top suspect", top.getName() + " (" + Gui.number(threat) + "%)",
                    Gui.severity(threat, 30, 60)));
            }
        }
        playersLore.add(Gui.blank());
        playersLore.add(Gui.hint("Click", "to inspect players"));
        inventory.setItem(28, Gui.item(Material.PLAYER_HEAD, Gui.name("Players", Gui.BRAND), playersLore));
        slots.put(28, "players");

        List<dev.vectorguard.notification.FlagFeed.Flag> recent = plugin.getFlagFeed().recent();
        List<Component> feedLore = new ArrayList<>();
        feedLore.add(Gui.line("Flags kept", String.valueOf(recent.size()), Gui.VALUE));
        for (int i = 0; i < Math.min(3, recent.size()); i++) {
            var flag = recent.get(i);
            feedLore.add(Gui.text("  " + flag.playerName() + " ", Gui.VALUE).append(Gui.text(flag.checkName() + " "
                + Gui.number(flag.vl()) + " VL", Gui.severity(flag.vl(), 3, 8))));
        }
        feedLore.add(Gui.blank());
        feedLore.add(Gui.hint("Click", "for the live feed"));
        inventory.setItem(30, Gui.item(Material.CLOCK, Gui.name("Recent flags", Gui.BRAND), feedLore));
        slots.put(30, "feed");

        inventory.setItem(32, Gui.item(Material.ANVIL, Gui.name("Punishments", Gui.BRAND), List.of(
            Gui.line("Alert", Gui.number(cfg("punishments.alert-vl", 2.5D)) + " VL", Gui.WARN),
            Gui.line("Setback", Gui.number(cfg("punishments.setback-vl", 6.0D)) + " VL", Gui.ACCENT),
            Gui.line("Punish", Gui.number(cfg("punishments.punish-vl", 12.0D)) + " VL", Gui.OFF),
            Gui.blank(),
            Gui.line("Alerts / setbacks / punish", onOff("punishments.alerts-enabled") + " / "
                + onOff("punishments.setbacks-enabled") + " / " + onOff("punishments.punish-enabled"), Gui.VALUE),
            Gui.blank(),
            Gui.hint("Click", "to edit the ladder and switches"))));
        slots.put(32, "punishments");

        inventory.setItem(34, Gui.item(Material.COMPARATOR, Gui.name("Settings", Gui.BRAND), List.of(
            Gui.text("Exemptions, latency, worlds, history,", Gui.LABEL),
            Gui.text("logging, notifications, proxy.", Gui.LABEL),
            Gui.blank(),
            Gui.hint("Click", "to open"))));
        slots.put(34, "settings");

        List<Component> profileLore = new ArrayList<>();
        profileLore.add(Gui.text("Stricter or more lenient checks", Gui.LABEL));
        profileLore.add(Gui.text("per permission group.", Gui.LABEL));
        profileLore.add(Gui.blank());
        for (var profile : plugin.getStrictness().profiles()) {
            profileLore.add(Gui.text("  " + profile.name() + " ", Gui.VALUE)
                .append(Gui.text(playersWithProfile(profile.name()) + " online", Gui.LABEL)));
        }
        profileLore.add(Gui.blank());
        profileLore.add(Gui.hint("Click", "to edit"));
        inventory.setItem(37, Gui.item(Material.TARGET, Gui.name("Strictness profiles", Gui.BRAND), profileLore));
        slots.put(37, "profiles");

        var preference = plugin.getAlertPreferences().get(player.getUniqueId());
        inventory.setItem(39, Gui.item(Material.BELL, Gui.name("My alerts", Gui.BRAND), List.of(
            Gui.line("Alerts", preference.muted() ? "muted" : "on", preference.muted() ? Gui.OFF : Gui.ON),
            Gui.line("From VL", Gui.number(preference.minVl()), Gui.VALUE),
            Gui.line("Debug on me", plugin.getDebugManager().isDebugEnabled(player.getUniqueId()) ? "on" : "off", Gui.VALUE),
            Gui.blank(),
            Gui.hint("Click", "to change"))));
        slots.put(39, "admin");

        inventory.setItem(41, Gui.item(Material.ELYTRA, Gui.name("Engine & setbacks", Gui.BRAND), List.of(
            Gui.line("Movement engine", onOff("movement-engine.enabled"), Gui.VALUE),
            Gui.line("Instant setback from", Gui.number(cfg("checks.movement.prediction.thresholds.instant-setback-offset", 0.03D))
                + " blocks", Gui.VALUE),
            Gui.line("NoFall damage", onOff("checks.movement.groundspoof.thresholds.apply-fall-damage"), Gui.VALUE),
            Gui.blank(),
            Gui.hint("Click", "for quick settings"))));
        slots.put(41, "quick");

        long stopped = plugin.getPreventionManager().preventedCounts().values().stream().mapToLong(java.util.concurrent.atomic.AtomicLong::get).sum();
        inventory.setItem(43, Gui.item(Material.SHIELD, Gui.name("Prevention", Gui.BRAND), List.of(
            Gui.text("Cheated hits, breaks, placements and", Gui.LABEL),
            Gui.text("inventory actions are cancelled.", Gui.LABEL),
            Gui.line("Status", plugin.getPreventionManager().isEnabled() ? "on" : "off",
                plugin.getPreventionManager().isEnabled() ? Gui.ON : Gui.OFF),
            Gui.line("Actions stopped", String.valueOf(stopped), Gui.VALUE),
            Gui.blank(),
            Gui.hint("Click", "to configure"))));
        slots.put(43, "prevention");

        inventory.setItem(46, Gui.item(Material.LIME_DYE, Gui.name("Reload", Gui.ON), List.of(
            Gui.text("Re-read config.yml and messages.yml", Gui.LABEL),
            Gui.text("and apply them to the running plugin.", Gui.LABEL))));
        slots.put(46, "reload");
        inventory.setItem(Gui.CLOSE, Gui.close());
        inventory.setItem(52, Gui.item(Material.WRITABLE_BOOK, Gui.name("Save", Gui.ON), List.of(
            Gui.text("Write the current values to config.yml.", Gui.LABEL),
            Gui.text("Menus also save when closed.", Gui.HINT))));
        slots.put(52, "save");

        player.openInventory(inventory);
    }

    private void handleMain(Player player, VectorGuardGuiHolder holder, int slot) {
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        Gui.click(player);
        if (action.startsWith("category:")) {
            openChecks(player, action.substring("category:".length()), 0);
            return;
        }
        switch (action) {
            case "players" -> openPlayers(player, 0);
            case "punishments" -> openPunishments(player);
            case "settings" -> openSettings(player);
            case "feed" -> openFeed(player, 0);
            case "profiles" -> openProfiles(player);
            case "admin" -> openAdmin(player);
            case "quick" -> openQuick(player);
            case "prevention" -> openPrevention(player);
            case "reload" -> {
                plugin.reloadPluginConfig();
                player.sendMessage(plugin.getMessages().get("runtime-reloaded"));
                openMain(player);
            }
            case "save" -> {
                plugin.saveConfig();
                player.sendMessage(plugin.getMessages().get("config-saved"));
                openMain(player);
            }
            default -> {
            }
        }
    }

    // ================================================================== checks

    private List<Check> checksIn(String category) {
        return plugin.getCheckManager().getChecks().stream()
            .filter(c -> c.getCategory().name().equals(category))
            .toList();
    }

    private void openChecks(Player player, String category, int page) {
        List<Check> checks = checksIn(category);
        int pages = pages(checks.size());
        page = Math.max(0, Math.min(page, pages - 1));

        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.CHECKS, slots, category, page,
            Gui.pretty(category.toLowerCase(Locale.ROOT)) + " checks");

        long on = checks.stream().filter(Check::isEnabled).count();
        inventory.setItem(Gui.HEADER, Gui.item(CheckInfo.categoryIcon(category),
            Gui.name(Gui.pretty(category.toLowerCase(Locale.ROOT)) + " checks", Gui.BRAND), List.of(
                Gui.line("Enabled", on + " / " + checks.size(), on == checks.size() ? Gui.ON : Gui.WARN),
                Gui.blank(),
                Gui.hint("Left click", "to enable all"),
                Gui.hint("Right click", "to disable all"))));
        slots.put(Gui.HEADER, "all");

        int index = page * Gui.CONTENT_SLOTS.length;
        for (int i = 0; i < Gui.CONTENT_SLOTS.length && index < checks.size(); i++, index++) {
            Check check = checks.get(index);
            inventory.setItem(Gui.CONTENT_SLOTS[i], checkItem(check, true));
            slots.put(Gui.CONTENT_SLOTS[i], check.getId());
        }

        Gui.footer(inventory, true, page, pages);
        player.openInventory(inventory);
    }

    private org.bukkit.inventory.ItemStack checkItem(Check check, boolean withHints) {
        CheckInfo info = CheckInfo.of(check.getId());
        String root = check.getConfigPath();
        boolean enabled = check.isEnabled();
        List<Component> lore = new ArrayList<>(Gui.wrap(info.description(), 34));
        lore.add(Gui.blank());
        lore.add(Gui.line("Status", enabled ? "● Enabled" : "○ Disabled", enabled ? Gui.ON : Gui.OFF));
        lore.add(Gui.line("Buffer", Gui.number(cfg(root + ".buffer-threshold", 3.0D))
            + "  VL/breach " + Gui.number(cfg(root + ".vl-per-breach", 1.0D)), Gui.VALUE));
        boolean override = plugin.getConfig().isConfigurationSection(root + ".punishments");
        lore.add(Gui.line("Punishments", override ? "own ladder" : "global", override ? Gui.ACCENT : Gui.LABEL));

        List<Map.Entry<String, Double>> top = topViolators(check.getId(), 3);
        lore.add(Gui.line("Flagged now", top.isEmpty() ? "nobody" : String.valueOf(countFlagged(check.getId())),
            top.isEmpty() ? Gui.ON : Gui.WARN));
        for (Map.Entry<String, Double> entry : top) {
            lore.add(Gui.text("  " + entry.getKey() + " ", Gui.LABEL)
                .append(Gui.text(Gui.number(entry.getValue()) + " VL", Gui.severity(entry.getValue(), 3, 8))));
        }
        if (withHints) {
            lore.add(Gui.blank());
            lore.add(Gui.hint("Left click", "to " + (enabled ? "disable" : "enable")));
            lore.add(Gui.hint("Right click", "for settings"));
        }
        return Gui.item(info.icon(), Gui.name(check.getDisplayName(), enabled ? Gui.ON : Gui.OFF), lore, enabled);
    }

    private void handleChecks(Player player, VectorGuardGuiHolder holder, int slot, ClickType click) {
        String category = holder.getContext();
        if (handleFooter(player, holder, slot, () -> openMain(player),
            page -> openChecks(player, category, page), pages(checksIn(category).size()))) {
            return;
        }
        String id = holder.getSlotMap().get(slot);
        if (id == null) {
            return;
        }
        if (id.equals("all")) {
            boolean enable = !click.isRightClick();
            for (Check check : checksIn(category)) {
                plugin.getConfig().set(check.getConfigPath() + ".enabled", enable);
            }
            apply();
            Gui.toggle(player, enable);
            openChecks(player, category, holder.getPage());
            return;
        }
        Check check = findCheck(id);
        if (check == null) {
            return;
        }
        if (click.isRightClick() || click.isShiftClick()) {
            Gui.click(player);
            openCheckDetail(player, id);
            return;
        }
        boolean enable = !check.isEnabled();
        plugin.getConfig().set(check.getConfigPath() + ".enabled", enable);
        apply();
        Gui.toggle(player, enable);
        openChecks(player, category, holder.getPage());
    }

    private void openCheckDetail(Player player, String checkId) {
        Check check = findCheck(checkId);
        if (check == null) {
            return;
        }
        String root = check.getConfigPath();
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.CHECK_DETAIL, slots, checkId, 0, check.getDisplayName());

        inventory.setItem(Gui.HEADER, checkItem(check, false));

        boolean enabled = check.isEnabled();
        inventory.setItem(19, Gui.item(enabled ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
            Gui.name(enabled ? "Enabled" : "Disabled", enabled ? Gui.ON : Gui.OFF),
            List.of(Gui.hint("Click", "to " + (enabled ? "disable" : "enable")))));
        slots.put(19, "toggle");

        numberItem(inventory, slots, 21, Material.HOPPER, "Buffer threshold",
            "Evidence needed before a violation is added.", root + ".buffer-threshold", 0.25D);
        numberItem(inventory, slots, 22, Material.EXPERIENCE_BOTTLE, "VL per breach",
            "Violation level added each time the buffer fills.", root + ".vl-per-breach", 0.25D);
        numberItem(inventory, slots, 23, Material.CLOCK, "Buffer decay per tick",
            "How fast unconfirmed evidence fades.", root + ".buffer-decay-per-tick", 0.01D);
        numberItem(inventory, slots, 24, Material.CLOCK, "VL decay per tick",
            "How fast violation levels fade.", root + ".vl-decay-per-tick", 0.001D);

        ConfigurationSection thresholds = plugin.getConfig().getConfigurationSection(root + ".thresholds");
        int thresholdCount = thresholds == null ? 0 : thresholds.getKeys(false).size();
        toggleItem(inventory, slots, 28, Material.BELL, "Alert only",
            "Only alert; never set back or punish for this check.", root + ".alert-only", check.isAlertOnly());
        toggleItem(inventory, slots, 29, Material.ENDER_PEARL, "Setbacks",
            "Teleport the player back when the setback VL is reached.", root + ".setback", check.setsBack());
        toggleItem(inventory, slots, 30, Material.IRON_SWORD, "Punishments",
            "Run the punish command when the punish VL is reached.", root + ".punish", check.punishes());

        inventory.setItem(32, Gui.item(Material.REPEATER, Gui.name("Thresholds", Gui.BRAND), List.of(
            Gui.line("Values", String.valueOf(thresholdCount), Gui.VALUE),
            Gui.blank(),
            Gui.hint("Click", "to tune the detection"))));
        slots.put(32, "thresholds");

        inventory.setItem(34, Gui.item(Material.MILK_BUCKET, Gui.name("Reset violations", Gui.BRAND), List.of(
            Gui.text("Sets every online player's VL", Gui.LABEL),
            Gui.text("for this check back to 0.", Gui.LABEL),
            Gui.blank(),
            Gui.hint("Shift click", "to reset"))));
        slots.put(34, "reset");

        boolean override = plugin.getConfig().isConfigurationSection(root + ".punishments");
        PunishmentSettings punish = plugin.getPunishmentPipeline().settingsFor(check);
        List<Component> punishLore = new ArrayList<>();
        punishLore.add(Gui.line("Using", override ? "this check's own ladder" : "the global ladder", override ? Gui.ACCENT : Gui.LABEL));
        punishLore.add(Gui.line("Alert / setback / punish", Gui.number(punish.alertVl()) + " / "
            + Gui.number(punish.setbackVl()) + " / " + Gui.number(punish.punishVl()), Gui.VALUE));
        punishLore.add(Gui.blank());
        punishLore.add(Gui.hint("Click", override ? "to edit" : "to give this check its own ladder"));
        if (override) {
            punishLore.add(Gui.hint("Shift click", "to go back to the global ladder"));
        }
        inventory.setItem(33, Gui.item(override ? Material.IRON_AXE : Material.WOODEN_AXE,
            Gui.name("Punishment ladder", Gui.BRAND), punishLore));
        slots.put(33, "punishments");

        List<Component> violatorLore = new ArrayList<>();
        List<Map.Entry<String, Double>> top = topViolators(checkId, 6);
        if (top.isEmpty()) {
            violatorLore.add(Gui.text("Nobody is flagged right now.", Gui.ON));
        }
        for (Map.Entry<String, Double> entry : top) {
            TextColor color = Gui.severity(entry.getValue(), 3, 8);
            violatorLore.add(Gui.text(Gui.bar(entry.getValue() / Math.max(1.0D, punish.punishVl()), 10) + " ", color)
                .append(Gui.text(entry.getKey() + " ", Gui.VALUE))
                .append(Gui.text(Gui.number(entry.getValue()) + " VL", color)));
        }
        violatorLore.add(Gui.blank());
        violatorLore.add(Gui.hint("Click", "to inspect players"));
        inventory.setItem(40, Gui.item(Material.SKELETON_SKULL, Gui.name("Current violators", Gui.BRAND), violatorLore));
        slots.put(40, "players");

        Gui.footer(inventory, true, 0, 1);
        player.openInventory(inventory);
    }

    private void handleCheckDetail(Player player, VectorGuardGuiHolder holder, int slot, ClickType click) {
        String checkId = holder.getContext();
        Check check = findCheck(checkId);
        if (check == null) {
            return;
        }
        if (handleFooter(player, holder, slot, () -> openChecks(player, check.getCategory().name(), 0), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        String root = check.getConfigPath();
        switch (action) {
            case "toggle" -> {
                boolean enable = !check.isEnabled();
                plugin.getConfig().set(root + ".enabled", enable);
                apply();
                Gui.toggle(player, enable);
            }
            case "thresholds" -> {
                Gui.click(player);
                openSection(player, root + ".thresholds", 0);
                return;
            }
            case "punishments" -> {
                String path = root + ".punishments";
                if (click.isShiftClick()) {
                    plugin.getConfig().set(path, null);
                    apply();
                    Gui.toggle(player, false);
                    break;
                }
                if (!plugin.getConfig().isConfigurationSection(path)) {
                    // Start from the values the check uses today, so creating the override changes nothing
                    PunishmentSettings current = plugin.getPunishmentPipeline().settingsFor(check);
                    plugin.getConfig().set(path + ".alert-vl", current.alertVl());
                    plugin.getConfig().set(path + ".setback-vl", current.setbackVl());
                    plugin.getConfig().set(path + ".punish-vl", current.punishVl());
                    apply();
                }
                Gui.click(player);
                openSection(player, path, 0);
                return;
            }
            case "players" -> {
                Gui.click(player);
                openPlayers(player, 0);
                return;
            }
            case "reset" -> {
                if (!click.isShiftClick()) {
                    Gui.deny(player);
                    return;
                }
                for (Player online : Bukkit.getOnlinePlayers()) {
                    ViolationState state = plugin.getViolationManager().getState(online.getUniqueId(), check.getId());
                    if (state != null) {
                        synchronized (state) {
                            state.setViolationLevel(0.0D);
                            state.setBuffer(0.0D);
                        }
                    }
                }
                Gui.toggle(player, false);
            }
            default -> {
                if (action.startsWith("toggle:")) {
                    toggleClick(player, action.substring("toggle:".length()));
                } else {
                    adjustNumberClick(player, action, click);
                }
            }
        }
        openCheckDetail(player, checkId);
    }

    // ================================================================== generic section editor

    /**
     * Any config section: numbers adjust with clicks, booleans toggle, include/exclude switches,
     * nested sections open, lists and text are shown and edited in config.yml.
     */
    private void openSection(Player player, String path, int page) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(path);
        if (section == null) {
            Gui.deny(player);
            player.sendMessage(plugin.getMessages().get("gui-edit-hint", "%key%", path));
            return;
        }

        List<String> keys = new ArrayList<>(section.getKeys(false));
        int pages = pages(keys.size());
        page = Math.max(0, Math.min(page, pages - 1));
        Map<Integer, String> slots = new HashMap<>();
        String last = path.substring(path.lastIndexOf('.') + 1);
        Inventory inventory = create(GuiType.SECTION, slots, path, page, Gui.pretty(last));

        inventory.setItem(Gui.HEADER, Gui.item(Material.KNOWLEDGE_BOOK, Gui.name(Gui.pretty(last), Gui.BRAND), List.of(
            Gui.line("Path", path, Gui.LABEL),
            Gui.line("Values", String.valueOf(keys.size()), Gui.VALUE))));

        int index = page * Gui.CONTENT_SLOTS.length;
        for (int i = 0; i < Gui.CONTENT_SLOTS.length && index < keys.size(); i++, index++) {
            String key = keys.get(index);
            String fullPath = path + "." + key;
            Object value = section.get(key);
            int slot = Gui.CONTENT_SLOTS[i];
            slots.put(slot, key);

            if (value instanceof Boolean on) {
                inventory.setItem(slot, Gui.item(on ? Material.LIME_DYE : Material.GRAY_DYE,
                    Gui.name(Gui.pretty(key), on ? Gui.ON : Gui.OFF), List.of(
                        Gui.line("Value", on ? "on" : "off", on ? Gui.ON : Gui.OFF),
                        defaultLine(fullPath),
                        Gui.blank(),
                        Gui.hint("Click", "to toggle")), on));
            } else if (value instanceof Number number) {
                inventory.setItem(slot, numberStack(Material.REPEATER, Gui.pretty(key), null, fullPath,
                    number.doubleValue(), stepFor(number.doubleValue())));
            } else if (isModeValue(value)) {
                inventory.setItem(slot, Gui.item(Material.COMPASS, Gui.name(Gui.pretty(key), Gui.ACCENT), List.of(
                    Gui.line("Value", String.valueOf(value), Gui.VALUE),
                    Gui.text("include: only the listed entries", Gui.HINT),
                    Gui.text("exclude: everything but the listed entries", Gui.HINT),
                    Gui.blank(),
                    Gui.hint("Click", "to switch"))));
            } else if (value instanceof ConfigurationSection nested) {
                inventory.setItem(slot, Gui.item(Material.CHEST, Gui.name(Gui.pretty(key), Gui.BRAND), List.of(
                    Gui.line("Values", String.valueOf(nested.getKeys(false).size()), Gui.VALUE),
                    Gui.blank(),
                    Gui.hint("Click", "to open"))));
            } else if (value instanceof List<?> list) {
                List<Component> lore = new ArrayList<>();
                lore.add(Gui.line("Entries", String.valueOf(list.size()), Gui.VALUE));
                for (int j = 0; j < Math.min(6, list.size()); j++) {
                    lore.add(Gui.text("  • " + list.get(j), Gui.LABEL));
                }
                if (list.size() > 6) {
                    lore.add(Gui.text("  … and " + (list.size() - 6) + " more", Gui.HINT));
                }
                lore.add(Gui.blank());
                lore.add(Gui.text("Edit in config.yml, then /vg reload.", Gui.HINT));
                inventory.setItem(slot, Gui.item(Material.BOOK, Gui.name(Gui.pretty(key), Gui.ACCENT), lore));
            } else {
                inventory.setItem(slot, Gui.item(Material.NAME_TAG, Gui.name(Gui.pretty(key), Gui.ACCENT), List.of(
                    Gui.line("Value", String.valueOf(value), Gui.VALUE),
                    Gui.blank(),
                    Gui.text("Edit in config.yml, then /vg reload.", Gui.HINT))));
            }
        }

        Gui.footer(inventory, true, page, pages);
        player.openInventory(inventory);
    }

    private void handleSection(Player player, VectorGuardGuiHolder holder, int slot, ClickType click) {
        String path = holder.getContext();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(path);
        int pages = section == null ? 1 : pages(section.getKeys(false).size());
        if (handleFooter(player, holder, slot, () -> sectionParent(player, path),
            page -> openSection(player, path, page), pages)) {
            return;
        }

        String key = holder.getSlotMap().get(slot);
        if (key == null) {
            return;
        }
        String fullPath = path + "." + key;
        Object value = plugin.getConfig().get(fullPath);
        if (value instanceof ConfigurationSection) {
            Gui.click(player);
            openSection(player, fullPath, 0);
            return;
        }
        if (value instanceof Boolean on) {
            plugin.getConfig().set(fullPath, !on);
            apply();
            Gui.toggle(player, !on);
        } else if (value instanceof Number) {
            adjustNumberClick(player, fullPath, click);
        } else if (isModeValue(value)) {
            plugin.getConfig().set(fullPath, "include".equalsIgnoreCase((String) value) ? "exclude" : "include");
            apply();
            Gui.click(player);
        } else {
            Gui.deny(player);
            player.sendMessage(plugin.getMessages().get("gui-edit-hint", "%key%", fullPath));
            return;
        }
        openSection(player, path, holder.getPage());
    }

    /** Back from a section: a check's thresholds or punishments go to the check, top-level ones to settings. */
    private void sectionParent(Player player, String path) {
        int dot = path.lastIndexOf('.');
        if (path.startsWith("strictness.profiles")) {
            openProfiles(player);
        } else if (path.startsWith("checks.") && (path.endsWith(".thresholds") || path.endsWith(".punishments"))) {
            String checkPath = path.substring(0, dot);
            openCheckDetail(player, checkPath.substring(checkPath.lastIndexOf('.') + 1));
        } else if (dot < 0) {
            openSettings(player);
        } else {
            openSection(player, path.substring(0, dot), 0);
        }
    }

    private static boolean isModeValue(Object value) {
        return value instanceof String text && (text.equalsIgnoreCase("include") || text.equalsIgnoreCase("exclude"));
    }

    // ================================================================== settings and punishments

    private void openSettings(Player player) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.SETTINGS, slots, null, 0, "Settings");
        inventory.setItem(Gui.HEADER, Gui.item(Material.COMPARATOR, Gui.name("Settings", Gui.BRAND), List.of(
            Gui.text("Changes apply immediately.", Gui.LABEL))));

        int i = 0;
        for (Map.Entry<String, Object[]> entry : SETTINGS.entrySet()) {
            if (plugin.getConfig().getConfigurationSection(entry.getKey()) == null) {
                continue;
            }
            int slot = Gui.CONTENT_SLOTS[i++];
            List<Component> lore = new ArrayList<>(Gui.wrap((String) entry.getValue()[1], 34));
            lore.add(Gui.blank());
            lore.add(Gui.hint("Click", "to edit"));
            inventory.setItem(slot, Gui.item((Material) entry.getValue()[0], Gui.name(Gui.pretty(entry.getKey()), Gui.BRAND), lore));
            slots.put(slot, entry.getKey());
        }

        Gui.footer(inventory, true, 0, 1);
        player.openInventory(inventory);
    }

    private void handleSettings(Player player, VectorGuardGuiHolder holder, int slot) {
        if (handleFooter(player, holder, slot, () -> openMain(player), page -> { }, 1)) {
            return;
        }
        String section = holder.getSlotMap().get(slot);
        if (section != null) {
            Gui.click(player);
            openSection(player, section, 0);
        }
    }

    private void openPunishments(Player player) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.PUNISHMENTS, slots, null, 0, "Punishments");

        double alert = cfg("punishments.alert-vl", 2.5D);
        double setback = cfg("punishments.setback-vl", 6.0D);
        double punish = cfg("punishments.punish-vl", 12.0D);
        inventory.setItem(Gui.HEADER, Gui.item(Material.ANVIL, Gui.name("Punishment ladder", Gui.BRAND), List.of(
            Gui.text("As a player's VL for a check rises:", Gui.LABEL),
            Gui.text(" alert ", Gui.WARN).append(Gui.text(Gui.number(alert), Gui.VALUE))
                .append(Gui.text("  →  setback ", Gui.ACCENT)).append(Gui.text(Gui.number(setback), Gui.VALUE))
                .append(Gui.text("  →  punish ", Gui.OFF)).append(Gui.text(Gui.number(punish), Gui.VALUE)),
            Gui.blank(),
            Gui.text("Checks with their own ladder override this.", Gui.HINT))));

        numberItem(inventory, slots, 20, Material.BELL, "Alert at", "Staff are alerted from this VL.", "punishments.alert-vl", 0.5D);
        numberItem(inventory, slots, 22, Material.ENDER_PEARL, "Setback at", "The player is moved back from this VL.", "punishments.setback-vl", 0.5D);
        numberItem(inventory, slots, 24, Material.IRON_AXE, "Punish at", "The punish command runs at this VL.", "punishments.punish-vl", 0.5D);
        numberItem(inventory, slots, 29, Material.CLOCK, "Alert cooldown (ms)", "Minimum time between alerts per player.", "punishments.alert-cooldown-ms", 100.0D);
        numberItem(inventory, slots, 31, Material.CLOCK, "Setback cooldown (ms)", "Minimum time between setbacks.", "punishments.setback-cooldown-ms", 100.0D);
        numberItem(inventory, slots, 33, Material.CLOCK, "Punish cooldown (ms)", "Minimum time between punishments.", "punishments.punish-cooldown-ms", 500.0D);

        List<Component> commandLore = new ArrayList<>();
        for (String command : PunishmentSettings.resolve(plugin.getConfig().getConfigurationSection("punishments"), null).commands()) {
            commandLore.add(Gui.text("/" + command, Gui.VALUE));
        }
        commandLore.add(Gui.blank());
        commandLore.add(Gui.text("Placeholders: %player% %check% %vl%", Gui.HINT));
        commandLore.add(Gui.text("Edit in config.yml, then /vg reload.", Gui.HINT));
        inventory.setItem(43, Gui.item(Material.PAPER, Gui.name("Punish command", Gui.BRAND), commandLore));
        toggleItem(inventory, slots, 37, Material.BELL, "Alerts", "Staff alerts for every check.", "punishments.alerts-enabled", true);
        toggleItem(inventory, slots, 39, Material.ENDER_PEARL, "Setbacks", "Teleporting players back, for every check.",
            "punishments.setbacks-enabled", true);
        toggleItem(inventory, slots, 41, Material.IRON_SWORD, "Punishments", "Running punish commands (kicks, bans), for every check.",
            "punishments.punish-enabled", true);

        Gui.footer(inventory, true, 0, 1);
        player.openInventory(inventory);
    }

    private void handlePunishments(Player player, VectorGuardGuiHolder holder, int slot, ClickType click) {
        if (handleFooter(player, holder, slot, () -> openMain(player), page -> { }, 1)) {
            return;
        }
        String path = holder.getSlotMap().get(slot);
        if (path != null) {
            if (path.startsWith("toggle:")) {
                toggleClick(player, path.substring("toggle:".length()));
            } else {
                adjustNumberClick(player, path, click);
            }
            openPunishments(player);
        }
    }

    // ================================================================== players

    private List<Player> playersByThreat() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.sort(Comparator.comparingDouble((Player p) -> plugin.getAdminNotifier().getThreatScore(p.getUniqueId()))
            .reversed().thenComparing(Player::getName));
        return players;
    }

    private void openPlayers(Player viewer, int page) {
        List<Player> players = playersByThreat();
        int pages = pages(players.size());
        page = Math.max(0, Math.min(page, pages - 1));
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.PLAYERS, slots, null, page, "Players");

        long flagged = players.stream().filter(p -> plugin.getAdminNotifier().getThreatScore(p.getUniqueId()) > 0).count();
        inventory.setItem(Gui.HEADER, Gui.item(Material.PLAYER_HEAD, Gui.name("Players", Gui.BRAND), List.of(
            Gui.line("Online", String.valueOf(players.size()), Gui.VALUE),
            Gui.line("With violations", String.valueOf(flagged), flagged > 0 ? Gui.WARN : Gui.ON),
            Gui.text("Sorted by threat score.", Gui.HINT))));

        int index = page * Gui.CONTENT_SLOTS.length;
        for (int i = 0; i < Gui.CONTENT_SLOTS.length && index < players.size(); i++, index++) {
            Player target = players.get(index);
            inventory.setItem(Gui.CONTENT_SLOTS[i], playerHead(target, true));
            slots.put(Gui.CONTENT_SLOTS[i], target.getUniqueId().toString());
        }

        Gui.footer(inventory, true, page, pages);
        viewer.openInventory(inventory);
    }

    private org.bukkit.inventory.ItemStack playerHead(Player target, boolean withHints) {
        double threat = plugin.getAdminNotifier().getThreatScore(target.getUniqueId());
        TextColor color = Gui.severity(threat, 30, 60);
        List<Component> lore = new ArrayList<>();
        lore.add(Gui.text("Threat ", Gui.LABEL).append(Gui.text(Gui.bar(threat / 100.0D, 10) + " ", color))
            .append(Gui.text(Gui.number(threat) + "%", color)));
        lore.add(Gui.line("Ping", target.getPing() + " ms", Gui.severity(target.getPing(), 150, 300)));
        lore.add(Gui.line("Client", clientVersion(target), Gui.VALUE));
        String status = plugin.getMovementManager().status(target);
        lore.add(Gui.line("Movement", status, status.startsWith("FAILING") ? Gui.OFF
            : status.equals("verified") ? Gui.ON : Gui.LABEL));
        lore.add(Gui.line("Strictness", plugin.getStrictness().profile(target).name(), Gui.VALUE));
        var exemption = plugin.getExemptionManager().activeManual().get(target.getUniqueId());
        if (exemption != null) {
            long minutes = Math.max(1L, (exemption.untilMillis() - System.currentTimeMillis()) / 60_000L);
            lore.add(Gui.line("Exempt", minutes + " min left", Gui.WARN));
        }

        List<Map.Entry<String, ViolationState>> states = sortedStates(target.getUniqueId());
        if (!states.isEmpty()) {
            lore.add(Gui.blank());
            for (int i = 0; i < Math.min(3, states.size()); i++) {
                Map.Entry<String, ViolationState> entry = states.get(i);
                double vl = entry.getValue().getViolationLevel();
                Check check = findCheck(entry.getKey());
                lore.add(Gui.text("  " + (check == null ? entry.getKey() : check.getDisplayName()) + " ", Gui.LABEL)
                    .append(Gui.text(Gui.number(vl) + " VL", Gui.severity(vl, 3, 8))));
            }
        }
        if (withHints) {
            lore.add(Gui.blank());
            lore.add(Gui.hint("Click", "to inspect"));
        }
        return Gui.head(target, Gui.name(target.getName(), color), lore);
    }

    private void openPlayer(Player viewer, UUID targetId) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null) {
            Gui.deny(viewer);
            viewer.sendMessage(plugin.getMessages().get("player-not-found"));
            openPlayers(viewer, 0);
            return;
        }
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.PLAYER, slots, targetId.toString(), 0, target.getName());
        inventory.setItem(Gui.HEADER, playerHead(target, false));

        List<Map.Entry<String, ViolationState>> states = sortedStates(targetId);
        long now = System.currentTimeMillis();
        int i = 0;
        for (Map.Entry<String, ViolationState> entry : states) {
            if (i >= Gui.CONTENT_SLOTS.length) {
                break;
            }
            Check check = findCheck(entry.getKey());
            ViolationState state = entry.getValue();
            double vl = state.getViolationLevel();
            double punishVl = check == null ? 12.0D : plugin.getPunishmentPipeline().settingsFor(check).punishVl();
            TextColor color = Gui.severity(vl / Math.max(1.0D, punishVl) * 100.0D, 25, 60);
            long ago = Math.max(0L, (now - state.getLastFlagMillis()) / 1000L);
            Material icon = CheckInfo.of(entry.getKey()).icon();
            int itemSlot = Gui.CONTENT_SLOTS[i++];
            inventory.setItem(itemSlot, Gui.item(icon,
                Gui.name(check == null ? entry.getKey() : check.getDisplayName(), color), List.of(
                    Gui.text(Gui.bar(vl / Math.max(1.0D, punishVl), 12) + " ", color)
                        .append(Gui.text(Gui.number(vl) + " / " + Gui.number(punishVl) + " VL", Gui.VALUE)),
                    Gui.line("Buffer", Gui.number(state.getBuffer()), Gui.VALUE),
                    Gui.line("Last flag", ago < 1 ? "just now" : ago + " s ago", Gui.LABEL),
                    Gui.blank(),
                    Gui.hint("Shift click", "to reset this check's VL"))));
            slots.put(itemSlot, "check:" + entry.getKey());
        }
        if (states.isEmpty()) {
            inventory.setItem(22, Gui.item(Material.LIME_DYE, Gui.name("No violations", Gui.ON), List.of(
                Gui.text("Nothing has flagged this player.", Gui.LABEL))));
        }

        int base = SIZE - 9;
        action(inventory, slots, base + 1, "teleport", Material.ENDER_PEARL, "Teleport", "Go to the player.");
        action(inventory, slots, base + 2, "history", Material.BOOK, "History", "Past flags with evidence.");
        action(inventory, slots, base + 3, "report", Material.PAPER, "Report", "Full threat report in chat.");
        action(inventory, slots, base + 5, "debug", Material.SPYGLASS, "Debug", "Toggle live debug output for this player.");
        inventory.setItem(base + 6, Gui.item(Material.TOTEM_OF_UNDYING, Gui.name("Exempt", Gui.BRAND), List.of(
            Gui.text("Skip every check for this player.", Gui.LABEL),
            Gui.blank(),
            Gui.hint("Left click", "5 minutes"),
            Gui.hint("Right click", "30 minutes"),
            Gui.hint("Shift click", "end the exemption"))));
        slots.put(base + 6, "exempt");
        action(inventory, slots, base + 7, "clear", Material.MILK_BUCKET, "Clear violations", "Shift click: reset all VLs to 0.");
        inventory.setItem(base, Gui.back());
        inventory.setItem(base + 4, Gui.close());
        viewer.openInventory(inventory);
    }

    private void action(Inventory inventory, Map<Integer, String> slots, int slot, String action, Material material,
                        String name, String description) {
        inventory.setItem(slot, Gui.item(material, Gui.name(name, Gui.BRAND), List.of(Gui.text(description, Gui.LABEL))));
        slots.put(slot, action);
    }

    private void handlePlayers(Player viewer, VectorGuardGuiHolder holder, int slot) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> openPlayers(viewer, page),
            pages(Bukkit.getOnlinePlayers().size()))) {
            return;
        }
        String id = holder.getSlotMap().get(slot);
        if (id != null) {
            Gui.click(viewer);
            openPlayer(viewer, UUID.fromString(id));
        }
    }

    private void handlePlayer(Player viewer, VectorGuardGuiHolder holder, int slot, ClickType click) {
        UUID targetId = UUID.fromString(holder.getContext());
        if (handleFooter(viewer, holder, slot, () -> openPlayers(viewer, 0), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        Player target = Bukkit.getPlayer(targetId);
        if (action == null) {
            return;
        }
        if (target == null) {
            Gui.deny(viewer);
            openPlayers(viewer, 0);
            return;
        }
        switch (action) {
            case "teleport" -> {
                viewer.closeInventory();
                viewer.teleport(target.getLocation());
                Gui.click(viewer);
                return;
            }
            case "history", "report" -> {
                viewer.closeInventory();
                viewer.performCommand("vg " + action + " " + target.getName());
                return;
            }
            case "debug" -> {
                viewer.performCommand("vg debug " + target.getName());
                Gui.click(viewer);
            }
            case "exempt" -> {
                if (click.isShiftClick()) {
                    plugin.getExemptionManager().revoke(targetId);
                    Gui.toggle(viewer, false);
                } else {
                    plugin.getExemptionManager().grant(targetId, target.getName(),
                        click.isRightClick() ? EXEMPT_MILLIS * 6 : EXEMPT_MILLIS);
                    Gui.toggle(viewer, true);
                }
            }
            case "clear" -> {
                if (!click.isShiftClick()) {
                    Gui.deny(viewer);
                    return;
                }
                plugin.getViolationManager().clear(targetId);
                plugin.getAdminNotifier().clearPlayer(targetId);
                Gui.toggle(viewer, false);
            }
            default -> {
                if (!action.startsWith("check:") || !click.isShiftClick()) {
                    return;
                }
                ViolationState state = plugin.getViolationManager().getState(targetId, action.substring("check:".length()));
                if (state != null) {
                    synchronized (state) {
                        state.setViolationLevel(0.0D);
                        state.setBuffer(0.0D);
                    }
                }
                Gui.toggle(viewer, false);
            }
        }
        openPlayer(viewer, targetId);
    }

    private String clientVersion(Player player) {
        try {
            User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
            return user == null || user.getClientVersion() == null ? "unknown" : user.getClientVersion().getReleaseName();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    // ================================================================== live feed

    private void openFeed(Player viewer, int page) {
        List<dev.vectorguard.notification.FlagFeed.Flag> flags = plugin.getFlagFeed().recent();
        int pages = pages(flags.size());
        page = Math.max(0, Math.min(page, pages - 1));
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.FEED, slots, null, page, "Recent flags");
        inventory.setItem(Gui.HEADER, Gui.item(Material.CLOCK, Gui.name("Recent flags", Gui.BRAND), List.of(
            Gui.text("The last " + flags.size() + " flags of every player, newest first.", Gui.LABEL),
            Gui.blank(),
            Gui.hint("Shift click", "to clear the feed"))));
        slots.put(Gui.HEADER, "clear");

        long now = System.currentTimeMillis();
        int index = page * Gui.CONTENT_SLOTS.length;
        for (int i = 0; i < Gui.CONTENT_SLOTS.length && index < flags.size(); i++, index++) {
            var flag = flags.get(index);
            long ago = Math.max(0L, (now - flag.timeMillis()) / 1000L);
            List<Component> lore = new ArrayList<>();
            lore.add(Gui.line("Player", flag.playerName(), Gui.VALUE));
            lore.add(Gui.line("VL", Gui.number(flag.vl()), Gui.severity(flag.vl(), 3, 8)));
            lore.add(Gui.line("When", ago < 60 ? ago + " s ago" : ago / 60 + " min ago", Gui.LABEL));
            lore.add(Gui.blank());
            lore.addAll(Gui.wrap(flag.details(), 40));
            lore.add(Gui.blank());
            lore.add(Gui.hint("Click", "to inspect the player"));
            inventory.setItem(Gui.CONTENT_SLOTS[i], Gui.item(CheckInfo.of(flag.checkId()).icon(),
                Gui.name(flag.checkName() + " · " + flag.playerName(), Gui.severity(flag.vl(), 3, 8)), lore));
            slots.put(Gui.CONTENT_SLOTS[i], flag.player().toString());
        }
        Gui.footer(inventory, true, page, pages);
        viewer.openInventory(inventory);
    }

    private void handleFeed(Player viewer, VectorGuardGuiHolder holder, int slot) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> openFeed(viewer, page),
            pages(plugin.getFlagFeed().recent().size()))) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        if (action.equals("clear")) {
            plugin.getFlagFeed().clear();
            Gui.toggle(viewer, false);
            openFeed(viewer, 0);
            return;
        }
        Gui.click(viewer);
        openPlayer(viewer, UUID.fromString(action));
    }

    // ================================================================== strictness profiles

    private void openProfiles(Player viewer) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.PROFILES, slots, null, 0, "Strictness profiles");
        inventory.setItem(Gui.HEADER, Gui.item(Material.TARGET, Gui.name("Strictness profiles", Gui.BRAND), List.of(
            Gui.text("Give a group the permission", Gui.LABEL),
            Gui.text("vectorguard.strictness.<name>, e.g.", Gui.LABEL),
            Gui.text("/lp group minehut permission set", Gui.VALUE),
            Gui.text("    vectorguard.strictness.strict true", Gui.VALUE),
            Gui.text("The first matching profile wins.", Gui.HINT))));

        int i = 0;
        for (var profile : plugin.getStrictness().profiles()) {
            if (i >= Gui.CONTENT_SLOTS.length - 1) {
                break;
            }
            int slot = Gui.CONTENT_SLOTS[i++];
            boolean strict = profile.evidenceMultiplier() >= 1.0D && profile.thresholdMultiplier() <= 1.0D;
            inventory.setItem(slot, Gui.item(strict ? Material.RED_BANNER : Material.LIME_BANNER,
                Gui.name(profile.name(), Gui.BRAND), List.of(
                    Gui.line("Permission", "vectorguard.strictness." + profile.name(), Gui.LABEL),
                    Gui.line("Evidence", "x" + Gui.number(profile.evidenceMultiplier()), Gui.VALUE),
                    Gui.line("VL thresholds", "x" + Gui.number(profile.thresholdMultiplier()), Gui.VALUE),
                    Gui.line("Movement tolerance", "x" + Gui.number(profile.movementMultiplier()), Gui.VALUE),
                    Gui.line("Online with it", String.valueOf(playersWithProfile(profile.name())), Gui.VALUE),
                    Gui.blank(),
                    Gui.hint("Click", "to edit"),
                    Gui.hint("Shift right click", "to delete"))));
            slots.put(slot, "profile:" + profile.name());
        }
        int addSlot = Gui.CONTENT_SLOTS[i];
        inventory.setItem(addSlot, Gui.item(Material.LIME_DYE, Gui.name("New profile", Gui.ON), List.of(
            Gui.text("Adds a profile with neutral values", Gui.LABEL),
            Gui.text("to tune from here.", Gui.LABEL))));
        slots.put(addSlot, "add");

        Gui.footer(inventory, true, 0, 1);
        viewer.openInventory(inventory);
    }

    private void handleProfiles(Player viewer, VectorGuardGuiHolder holder, int slot, ClickType click) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        if (action.equals("add")) {
            int n = 1;
            while (plugin.getConfig().isConfigurationSection("strictness.profiles.profile-" + n)) {
                n++;
            }
            String path = "strictness.profiles.profile-" + n;
            plugin.getConfig().set(path + ".evidence-multiplier", 1.0D);
            plugin.getConfig().set(path + ".vl-threshold-multiplier", 1.0D);
            plugin.getConfig().set(path + ".movement-threshold-multiplier", 1.0D);
            apply();
            Gui.toggle(viewer, true);
            viewer.sendMessage(plugin.getMessages().get("prefix") + "Added profile-" + n
                + ". Rename it in config.yml if you like, then /vg reload.");
            openProfiles(viewer);
            return;
        }
        String name = action.substring("profile:".length());
        if (click == ClickType.SHIFT_RIGHT) {
            plugin.getConfig().set("strictness.profiles." + name, null);
            apply();
            Gui.toggle(viewer, false);
            openProfiles(viewer);
            return;
        }
        Gui.click(viewer);
        openSection(viewer, "strictness.profiles." + name, 0);
    }

    // ================================================================== personal alert settings

    private void openAdmin(Player viewer) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.ADMIN, slots, null, 0, "My alerts");
        var preference = plugin.getAlertPreferences().get(viewer.getUniqueId());
        boolean debug = plugin.getDebugManager().isDebugEnabled(viewer.getUniqueId());
        inventory.setItem(Gui.HEADER, Gui.item(Material.BELL, Gui.name("My alerts", Gui.BRAND), List.of(
            Gui.text("Only for you; kept across restarts.", Gui.LABEL))));

        inventory.setItem(20, Gui.item(preference.muted() ? Material.GRAY_DYE : Material.LIME_DYE,
            Gui.name(preference.muted() ? "Alerts muted" : "Alerts on", preference.muted() ? Gui.OFF : Gui.ON), List.of(
                Gui.text("Chat alerts, sounds and action buttons.", Gui.LABEL),
                Gui.hint("Click", "to " + (preference.muted() ? "unmute" : "mute"))), !preference.muted()));
        slots.put(20, "mute");

        inventory.setItem(22, Gui.item(Material.EXPERIENCE_BOTTLE, Gui.name("Alert from VL", Gui.BRAND), List.of(
            Gui.text("Hide alerts below this VL.", Gui.LABEL),
            Gui.line("Value", Gui.number(preference.minVl()), Gui.VALUE),
            Gui.blank(),
            Gui.hint("Left / Right", "+/- 0.5"),
            Gui.hint("Shift", "+/- 5"),
            Gui.hint("Q", "back to 0"))));
        slots.put(22, "minvl");

        inventory.setItem(24, Gui.item(Material.SPYGLASS, Gui.name(debug ? "Debug on me: on" : "Debug on me: off",
            debug ? Gui.ON : Gui.OFF), List.of(
                Gui.text("Every flag on yourself, plus movement", Gui.LABEL),
                Gui.text("near-misses: the way to check for", Gui.LABEL),
                Gui.text("false positives while playing.", Gui.LABEL),
                Gui.hint("Click", "to toggle")), debug));
        slots.put(24, "debug");

        inventory.setItem(31, Gui.item(Material.ENDER_EYE, Gui.name("Debug everyone", Gui.BRAND), List.of(
            Gui.text("Debug output for every player at once.", Gui.LABEL),
            Gui.line("Now", plugin.getDebugManager().isDebugAll() ? "on" : "off", Gui.VALUE),
            Gui.hint("Click", "to toggle"))));
        slots.put(31, "debugall");

        Gui.footer(inventory, true, 0, 1);
        viewer.openInventory(inventory);
    }

    private void handleAdmin(Player viewer, VectorGuardGuiHolder holder, int slot, ClickType click) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        var preferences = plugin.getAlertPreferences();
        var current = preferences.get(viewer.getUniqueId());
        switch (action) {
            case "mute" -> {
                preferences.setMuted(viewer.getUniqueId(), !current.muted());
                Gui.toggle(viewer, current.muted());
            }
            case "minvl" -> {
                double next = current.minVl();
                if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
                    next = 0.0D;
                } else {
                    double step = click.isShiftClick() ? 5.0D : 0.5D;
                    next += click.isRightClick() ? -step : step;
                }
                preferences.setMinVl(viewer.getUniqueId(), Math.max(0.0D, next));
                Gui.click(viewer);
            }
            case "debug" -> {
                boolean on = plugin.getDebugManager().toggleDebug(viewer);
                Gui.toggle(viewer, on);
            }
            case "debugall" -> {
                boolean on = plugin.getDebugManager().toggleDebugAll();
                Gui.toggle(viewer, on);
            }
            default -> {
                return;
            }
        }
        openAdmin(viewer);
    }

    // ================================================================== engine and setbacks quick settings

    private void openQuick(Player viewer) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.QUICK, slots, null, 0, "Engine & setbacks");
        var movement = plugin.getMovementManager();
        inventory.setItem(Gui.HEADER, Gui.item(Material.ELYTRA, Gui.name("Engine & setbacks", Gui.BRAND), List.of(
            Gui.line("Players judged", String.valueOf(movement.trackedCount()), Gui.VALUE),
            Gui.line("Cost per packet", Gui.number(movement.averageMicros()) + " µs", Gui.VALUE),
            Gui.line("Simulations per packet", Gui.number(movement.averageSimulations()), Gui.VALUE))));

        toggleItem(inventory, slots, 19, Material.FEATHER, "Movement engine",
            "Predicts every movement packet. Off disables the movement checks.", "movement-engine.enabled", true);
        numberItem(inventory, slots, 20, Material.ENDER_PEARL, "Instant setback from",
            "Movement this far off (blocks) is set back in the same tick, so others never see it. 0 = off.",
            "checks.movement.prediction.thresholds.instant-setback-offset", 0.05D);
        numberItem(inventory, slots, 21, Material.COMPASS, "Prediction tolerance",
            "Offset (blocks) a movement may have before it fails. Vanilla matches to 0.0000001.",
            "checks.movement.prediction.thresholds.offset-threshold", 0.001D);
        numberItem(inventory, slots, 22, Material.CLOCK, "Grace after resync (packets)",
            "Packets not judged after a teleport or leaving water while velocity is re-learned.",
            "movement-engine.grace-ticks", 1.0D);
        toggleItem(inventory, slots, 23, Material.GRASS_BLOCK, "NoFall damage",
            "Deal the fall damage a NoFall cheat avoided when the fall lands.",
            "checks.movement.groundspoof.thresholds.apply-fall-damage", true);
        toggleItem(inventory, slots, 24, Material.ENDER_PEARL, "Prediction setbacks",
            "Prediction sets players back (instant and at the setback VL).",
            "checks.movement.prediction.setback", true);
        toggleItem(inventory, slots, 25, Material.IRON_SWORD, "Movement kicks",
            "Prediction runs its punish command at the punish VL.",
            "checks.movement.prediction.punish", true);

        toggleItem(inventory, slots, 29, Material.ENDER_PEARL, "All setbacks",
            "Master switch for every check's setbacks.", "punishments.setbacks-enabled", true);
        toggleItem(inventory, slots, 31, Material.IRON_SWORD, "All punishments",
            "Master switch for every punish command.", "punishments.punish-enabled", true);
        toggleItem(inventory, slots, 33, Material.BELL, "All alerts",
            "Master switch for staff alerts.", "punishments.alerts-enabled", true);

        boolean companion = plugin.getConfig().getBoolean("proxy.companion", false);
        boolean secret = !plugin.getConfig().getString("proxy.secret", "").isBlank();
        toggleItem(inventory, slots, 40, Material.ENDER_CHEST, "Proxy companion",
            "Trust client versions reported by the proxy (ViaVersion on Velocity/BungeeCord). "
                + (companion && !secret ? "proxy.secret is NOT set!" : "Secret " + (secret ? "set." : "not set.")),
            "proxy.companion", false);

        Gui.footer(inventory, true, 0, 1);
        viewer.openInventory(inventory);
    }

    private void handleQuick(Player viewer, VectorGuardGuiHolder holder, int slot, ClickType click) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        if (action.startsWith("toggle:")) {
            toggleClick(viewer, action.substring("toggle:".length()));
        } else {
            adjustNumberClick(viewer, action, click);
        }
        openQuick(viewer);
    }

    // ================================================================== prevention

    private void openPrevention(Player viewer) {
        Map<Integer, String> slots = new HashMap<>();
        Inventory inventory = create(GuiType.PREVENTION, slots, null, 0, "Prevention");
        List<Component> stats = new ArrayList<>();
        stats.add(Gui.text("Actions stopped since startup:", Gui.LABEL));
        var counts = new java.util.TreeMap<>(plugin.getPreventionManager().preventedCounts());
        if (counts.isEmpty()) {
            stats.add(Gui.text("  none yet", Gui.HINT));
        }
        counts.forEach((kind, count) -> stats.add(Gui.text("  " + Gui.pretty(kind) + " ", Gui.LABEL)
            .append(Gui.text(String.valueOf(count.get()), Gui.VALUE))));
        inventory.setItem(Gui.HEADER, Gui.item(Material.SHIELD, Gui.name("Prevention", Gui.BRAND), stats, true));

        String c = "prevention.combat.";
        toggleItem(inventory, slots, 10, Material.SHIELD, "Prevention", "Master switch for cancelling cheated actions.",
            "prevention.enabled", true);
        toggleItem(inventory, slots, 11, Material.TRIDENT, "Cancel reach hits", "Hits beyond reach, compensated for ping.", c + "reach", true);
        numberItem(inventory, slots, 12, Material.TRIDENT, "Reach leniency", "Blocks beyond the interaction range still allowed.",
            c + "reach-leniency", 0.05D);
        toggleItem(inventory, slots, 13, Material.STONE_BRICKS, "Cancel wall hits", "Hits with no line of sight.", c + "through-walls", true);
        toggleItem(inventory, slots, 14, Material.ENDER_EYE, "Cancel out-of-view hits", "Targets beyond the max angle (KillAura).",
            c + "out-of-view", true);
        numberItem(inventory, slots, 15, Material.COMPASS, "Max attack angle", "Degrees between the look and the target.",
            c + "max-attack-angle", 5.0D);
        toggleItem(inventory, slots, 16, Material.NETHERITE_SWORD, "Cancel multi-target", "Two entities hit in one client tick.",
            c + "multi-target", true);

        toggleItem(inventory, slots, 19, Material.NETHER_STAR, "Remove fake criticals", "Crits while the engine knows you are not falling.",
            c + "fake-criticals", true);
        toggleItem(inventory, slots, 20, Material.FEATHER, "Cancel fake mace falls", "Mace smash from a fall the engine did not see.",
            c + "fake-mace-falls", true);
        numberItem(inventory, slots, 21, Material.EXPERIENCE_BOTTLE, "Combat mitigation VL",
            "Hits are cancelled while a combat check flagged at or above this VL.", c + "prevent-vl", 0.25D);
        numberItem(inventory, slots, 22, Material.CLOCK, "Combat mitigation time (ms)",
            "How long after a flag hits stay cancelled.", c + "window-ms", 500.0D);
        numberItem(inventory, slots, 23, Material.IRON_SWORD, "Damage while mitigated",
            "0 cancels hits; 0.5 halves their damage instead.", c + "damage-multiplier", 0.1D);

        toggleItem(inventory, slots, 28, Material.DIAMOND_PICKAXE, "Cancel fast breaks", "The block stays when broken too early.",
            "prevention.world.fast-break", true);
        toggleItem(inventory, slots, 29, Material.BARRIER, "Cancel invalid placements", "Too far, hidden face or against air.",
            "prevention.world.invalid-placements", true);
        toggleItem(inventory, slots, 30, Material.SCAFFOLDING, "Undo unseen placements",
            "Blocks placed without looking at them are taken back.", "prevention.world.undo-unseen-placements", true);
        numberItem(inventory, slots, 31, Material.EXPERIENCE_BOTTLE, "Place mitigation VL",
            "All placements cancelled while Place flagged at or above this VL.", "prevention.world.prevent-vl", 0.25D);
        numberItem(inventory, slots, 33, Material.CHEST, "Inventory mitigation VL",
            "Clicks blocked while an inventory check flagged at or above this VL.", "prevention.inventory.prevent-vl", 0.25D);
        numberItem(inventory, slots, 34, Material.BOW, "Bow mitigation VL",
            "Shots blocked while BowManipulation flagged at or above this VL.", "prevention.bow.prevent-vl", 0.25D);
        numberItem(inventory, slots, 32, Material.END_CRYSTAL, "Crystal mitigation VL",
            "Crystal hits blocked while CrystalAura flagged at or above this VL.", "prevention.crystals.prevent-vl", 0.25D);

        Gui.footer(inventory, true, 0, 1);
        viewer.openInventory(inventory);
    }

    private void handlePrevention(Player viewer, VectorGuardGuiHolder holder, int slot, ClickType click) {
        if (handleFooter(viewer, holder, slot, () -> openMain(viewer), page -> { }, 1)) {
            return;
        }
        String action = holder.getSlotMap().get(slot);
        if (action == null) {
            return;
        }
        if (action.startsWith("toggle:")) {
            toggleClick(viewer, action.substring("toggle:".length()));
        } else {
            adjustNumberClick(viewer, action, click);
        }
        openPrevention(viewer);
    }

    // ================================================================== events

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof VectorGuardGuiHolder holder)) {
            return;
        }

        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= top.getSize()) {
            return;
        }
        if (slot == SIZE - 5) {
            player.closeInventory();
            Gui.click(player);
            return;
        }

        ClickType click = event.getClick();
        switch (holder.getType()) {
            case MAIN -> handleMain(player, holder, slot);
            case CHECKS -> handleChecks(player, holder, slot, click);
            case CHECK_DETAIL -> handleCheckDetail(player, holder, slot, click);
            case THRESHOLDS, SECTION -> handleSection(player, holder, slot, click);
            case PUNISHMENTS -> handlePunishments(player, holder, slot, click);
            case SETTINGS -> handleSettings(player, holder, slot);
            case PLAYERS -> handlePlayers(player, holder, slot);
            case PLAYER -> handlePlayer(player, holder, slot, click);
            case FEED -> handleFeed(player, holder, slot);
            case PROFILES -> handleProfiles(player, holder, slot, click);
            case ADMIN -> handleAdmin(player, holder, slot, click);
            case QUICK -> handleQuick(player, holder, slot, click);
            case PREVENTION -> handlePrevention(player, holder, slot, click);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof VectorGuardGuiHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof VectorGuardGuiHolder) {
            // Keep runtime and disk state synchronized whenever an admin uses the menus.
            plugin.saveConfig();
        }
    }

    /** Back and page buttons; returns true when the click was one of them. */
    private boolean handleFooter(Player player, VectorGuardGuiHolder holder, int slot, Runnable back,
                                 java.util.function.IntConsumer page, int pages) {
        int base = SIZE - 9;
        if (slot == base) {
            Gui.click(player);
            back.run();
            return true;
        }
        if (slot == base + 3 && holder.getPage() > 0) {
            Gui.click(player);
            page.accept(holder.getPage() - 1);
            return true;
        }
        if (slot == base + 5 && holder.getPage() < pages - 1) {
            Gui.click(player);
            page.accept(holder.getPage() + 1);
            return true;
        }
        return slot >= base;
    }

    // ================================================================== toggles

    private void toggleItem(Inventory inventory, Map<Integer, String> slots, int slot, Material material, String name,
                            String description, String path, boolean fallback) {
        boolean on = plugin.getConfig().getBoolean(path, fallback);
        List<Component> lore = new ArrayList<>(Gui.wrap(description, 34));
        lore.add(Gui.blank());
        lore.add(Gui.line("Now", on ? "on" : "off", on ? Gui.ON : Gui.OFF));
        lore.add(Gui.hint("Click", "to turn " + (on ? "off" : "on")));
        inventory.setItem(slot, Gui.item(material, Gui.name(name, on ? Gui.ON : Gui.OFF), lore, on));
        slots.put(slot, "toggle:" + path + "|" + fallback);
    }

    /** Flips a boolean setting; the action is "path|fallback". */
    private void toggleClick(Player player, String action) {
        int bar = action.lastIndexOf('|');
        String path = action.substring(0, bar);
        boolean fallback = Boolean.parseBoolean(action.substring(bar + 1));
        boolean on = !plugin.getConfig().getBoolean(path, fallback);
        plugin.getConfig().set(path, on);
        apply();
        Gui.toggle(player, on);
    }

    private String onOff(String path) {
        return plugin.getConfig().getBoolean(path, true) ? "on" : "off";
    }

    private long playersWithProfile(String name) {
        return Bukkit.getOnlinePlayers().stream()
            .filter(p -> plugin.getStrictness().profile(p).name().equals(name)).count();
    }

    // ================================================================== numbers

    private void numberItem(Inventory inventory, Map<Integer, String> slots, int slot, Material material, String name,
                            String description, String path, double step) {
        double value = cfg(path, 0.0D);
        inventory.setItem(slot, numberStack(material, name, description, path, value, stepFor(value)));
        slots.put(slot, path);
    }

    private org.bukkit.inventory.ItemStack numberStack(Material material, String name, String description, String path,
                                                       double value, double step) {
        List<Component> lore = new ArrayList<>();
        if (description != null) {
            lore.addAll(Gui.wrap(description, 34));
            lore.add(Gui.blank());
        }
        lore.add(Gui.line("Value", Gui.number(value), Gui.VALUE));
        lore.add(defaultLine(path));
        lore.add(Gui.blank());
        lore.add(Gui.hint("Left / Right", "+/- " + Gui.number(step)));
        lore.add(Gui.hint("Shift", "x10 step"));
        lore.add(Gui.hint("Q", "reset to default"));
        return Gui.item(material, Gui.name(name, Gui.BRAND), lore);
    }

    private Component defaultLine(String path) {
        Configuration defaults = plugin.getConfig().getDefaults();
        Object value = defaults == null ? null : defaults.get(path);
        if (value == null || value instanceof ConfigurationSection) {
            return Gui.line("Default", "none", Gui.HINT);
        }
        return Gui.line("Default", value instanceof Number number ? Gui.number(number.doubleValue()) : String.valueOf(value), Gui.HINT);
    }

    private void adjustNumberClick(Player player, String path, ClickType click) {
        double value = cfg(path, 0.0D);
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            Configuration defaults = plugin.getConfig().getDefaults();
            if (defaults != null && defaults.isSet(path)) {
                plugin.getConfig().set(path, defaults.get(path));
                apply();
                Gui.toggle(player, false);
            } else {
                Gui.deny(player);
            }
            return;
        }
        if (!click.isLeftClick() && !click.isRightClick()) {
            return;
        }
        Object current = plugin.getConfig().get(path);
        boolean integral = current instanceof Integer || current instanceof Long;
        double step = integral ? Math.max(1.0D, Math.round(stepFor(value))) : stepFor(value);
        if (click.isShiftClick()) {
            step *= 10.0D;
        }
        double next = Math.max(0.0D, click.isLeftClick() ? value + step : value - step);
        if (integral) {
            plugin.getConfig().set(path, Math.round(next));
        } else {
            // Snap away floating noise such as 0.30000000000000004
            double grain = step / 100.0D;
            plugin.getConfig().set(path, Math.round(next / grain) * grain);
        }
        apply();
        Gui.click(player);
    }

    /** A step that makes sense for the value's magnitude: 0.0005 -> 0.0001, 3 -> 0.25, 400 -> 10. */
    private static double stepFor(double value) {
        double magnitude = Math.abs(value);
        if (magnitude == 0.0D) return 0.1D;
        if (magnitude < 0.01D) return Math.pow(10, Math.floor(Math.log10(magnitude)));
        if (magnitude < 1.0D) return 0.01D;
        if (magnitude < 10.0D) return 0.25D;
        if (magnitude < 100.0D) return 1.0D;
        if (magnitude < 1000.0D) return 10.0D;
        return 100.0D;
    }

    // ================================================================== helpers

    private void apply() {
        plugin.saveConfig();
        plugin.applyRuntimeConfig();
    }

    private double cfg(String path, double fallback) {
        return plugin.getConfig().getDouble(path, fallback);
    }

    private static int pages(int items) {
        return Math.max(1, (items + Gui.CONTENT_SLOTS.length - 1) / Gui.CONTENT_SLOTS.length);
    }

    private List<Map.Entry<String, ViolationState>> sortedStates(UUID uniqueId) {
        Map<String, ViolationState> states = plugin.getViolationManager().getStates(uniqueId);
        List<Map.Entry<String, ViolationState>> list = new ArrayList<>();
        if (states != null) {
            for (Map.Entry<String, ViolationState> entry : states.entrySet()) {
                if (entry.getValue().getViolationLevel() >= 0.01D) {
                    list.add(entry);
                }
            }
        }
        list.sort(Comparator.comparingDouble((Map.Entry<String, ViolationState> e) -> e.getValue().getViolationLevel()).reversed());
        return list;
    }

    private List<Map.Entry<String, Double>> topViolators(String checkId, int limit) {
        List<Map.Entry<String, Double>> list = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            ViolationState state = plugin.getViolationManager().getState(online.getUniqueId(), checkId);
            if (state != null && state.getViolationLevel() >= 0.5D) {
                list.add(Map.entry(online.getName(), state.getViolationLevel()));
            }
        }
        list.sort(Map.Entry.<String, Double>comparingByValue().reversed());
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private long countFlagged(String checkId) {
        long count = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            ViolationState state = plugin.getViolationManager().getState(online.getUniqueId(), checkId);
            if (state != null && state.getViolationLevel() >= 0.5D) {
                count++;
            }
        }
        return count;
    }

    private long flaggedPlayers(List<Check> checks) {
        long count = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            for (Check check : checks) {
                ViolationState state = plugin.getViolationManager().getState(online.getUniqueId(), check.getId());
                if (state != null && state.getViolationLevel() >= 0.5D) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private Check findCheck(String checkId) {
        for (Check check : plugin.getCheckManager().getChecks()) {
            if (check.getId().equalsIgnoreCase(checkId)) {
                return check;
            }
        }
        return null;
    }
}
