package dev.vectorguard.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Theme and item building for the VectorGuard menus. */
final class Gui {
    static final TextColor BRAND = TextColor.color(0x3FD0FF);
    static final TextColor ACCENT = TextColor.color(0x8AE9FF);
    static final TextColor LABEL = NamedTextColor.GRAY;
    static final TextColor VALUE = NamedTextColor.WHITE;
    static final TextColor ON = TextColor.color(0x55FF7F);
    static final TextColor OFF = TextColor.color(0xFF5566);
    static final TextColor WARN = TextColor.color(0xFFC94D);
    static final TextColor HINT = TextColor.color(0x7A8A99);

    /** Inner area of a 54-slot menu: rows 2-5, columns 2-8. */
    static final int[] CONTENT_SLOTS = {
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34,
        37, 38, 39, 40, 41, 42, 43
    };

    static final int HEADER = 4;
    static final int BACK = 45;
    static final int PREVIOUS = 48;
    static final int CLOSE = 49;
    static final int NEXT = 50;

    private Gui() {
    }

    static Component title(String text) {
        return Component.text("VectorGuard ", BRAND).decorate(TextDecoration.BOLD)
            .append(Component.text("» ", NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false))
            .append(Component.text(text, NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false));
    }

    static Component text(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static Component name(String text, TextColor color) {
        return text(text, color).decorate(TextDecoration.BOLD);
    }

    /** "Label: value" lore line. */
    static Component line(String label, String value, TextColor valueColor) {
        return text(label + ": ", LABEL).append(text(value, valueColor));
    }

    static Component hint(String action, String effect) {
        return text("▸ ", BRAND).append(text(action, ACCENT)).append(text(" " + effect, HINT));
    }

    static Component blank() {
        return Component.empty();
    }

    /** Word-wraps a description into gray lore lines. */
    static List<Component> wrap(String description, int width) {
        List<Component> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : description.split(" ")) {
            if (current.length() > 0 && current.length() + word.length() + 1 > width) {
                lines.add(text(current.toString(), LABEL));
                current.setLength(0);
            }
            if (current.length() > 0) {
                current.append(' ');
            }
            current.append(word);
        }
        if (current.length() > 0) {
            lines.add(text(current.toString(), LABEL));
        }
        return lines;
    }

    static ItemStack item(Material material, Component name, List<Component> lore) {
        return item(material, name, lore, false);
    }

    static ItemStack item(Material material, Component name, List<Component> lore, boolean glow) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        meta.displayName(name);
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.values());
        if (glow) {
            try {
                meta.setEnchantmentGlintOverride(true);
            } catch (Throwable ignored) {
                // Servers before 1.20.5 have no glint override; the item just does not glow.
            }
        }
        stack.setItemMeta(meta);
        return stack;
    }

    static ItemStack head(OfflinePlayer owner, Component name, List<Component> lore) {
        ItemStack stack = item(Material.PLAYER_HEAD, name, lore);
        if (stack.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(owner);
            stack.setItemMeta(skull);
        }
        return stack;
    }

    /** Glass border around the content area, darker header and footer rows. */
    static void frame(Inventory inventory) {
        ItemStack edge = filler(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack side = filler(Material.GRAY_STAINED_GLASS_PANE);
        int size = inventory.getSize();
        for (int slot = 0; slot < size; slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (row == 0 || row == size / 9 - 1) {
                inventory.setItem(slot, edge);
            } else if (column == 0 || column == 8) {
                inventory.setItem(slot, side);
            }
        }
    }

    static ItemStack filler(Material material) {
        return item(material, Component.text(" "), List.of());
    }

    static ItemStack back() {
        return item(Material.ARROW, name("Back", VALUE), List.of(hint("Click", "to go back")));
    }

    static ItemStack close() {
        return item(Material.BARRIER, name("Close", OFF), List.of());
    }

    static ItemStack page(boolean next, int page, int pages) {
        return item(next ? Material.SPECTRAL_ARROW : Material.TIPPED_ARROW,
            name(next ? "Next page" : "Previous page", VALUE),
            List.of(text("Page " + (page + 1) + " of " + pages, LABEL)));
    }

    /** Back, close and page buttons on the bottom row. */
    static void footer(Inventory inventory, boolean back, int page, int pages) {
        int base = inventory.getSize() - 9;
        if (back) {
            inventory.setItem(base, back());
        }
        inventory.setItem(base + 4, close());
        if (page > 0) {
            inventory.setItem(base + 3, page(false, page, pages));
        }
        if (page < pages - 1) {
            inventory.setItem(base + 5, page(true, page, pages));
        }
    }

    static void click(Player player) {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5F, 1.4F);
    }

    static void toggle(Player player, boolean on) {
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6F, on ? 1.8F : 0.8F);
    }

    static void deny(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6F, 0.6F);
    }

    /** "offset-threshold" -> "Offset Threshold", "ping-cutoff-ms" -> "Ping Cutoff (ms)". */
    static String pretty(String key) {
        String[] parts = key.split("[-_.]");
        StringBuilder sb = new StringBuilder();
        String unit = null;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) continue;
            if (i == parts.length - 1 && (part.equals("ms") || part.equals("ticks") || part.equals("vl") || part.equals("hz"))) {
                unit = part.equals("vl") ? "VL" : part;
                continue;
            }
            if (sb.length() > 0) sb.append(' ');
            switch (part) {
                case "vl" -> sb.append("VL");
                case "cps" -> sb.append("CPS");
                case "tps" -> sb.append("TPS");
                default -> sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        if (unit != null) {
            if (unit.equals("VL")) {
                sb.append(" VL");
            } else {
                sb.append(" (").append(unit).append(')');
            }
        }
        return sb.toString();
    }

    static String number(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1.0E9) {
            return String.valueOf((long) value);
        }
        if (Math.abs(value) < 0.01) {
            return String.format(Locale.ROOT, "%.5f", value).replaceAll("0+$", "");
        }
        return String.format(Locale.ROOT, "%.3f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** Green below 30, yellow below 60, red above, for VLs and threat percentages. */
    static TextColor severity(double value, double warn, double danger) {
        return value >= danger ? OFF : value >= warn ? WARN : ON;
    }

    static String bar(double fraction, int width) {
        int filled = (int) Math.round(Math.max(0.0D, Math.min(1.0D, fraction)) * width);
        return "█".repeat(filled) + "░".repeat(width - filled);
    }
}
