package dev.vectorguard.gui;

import org.bukkit.Material;

import java.util.Map;

/** Icon and one-line description per check, for the menus. */
record CheckInfo(Material icon, String description) {

    private static final CheckInfo DEFAULT = new CheckInfo(Material.PAPER, "Detection check.");

    private static final Map<String, CheckInfo> INFO = Map.ofEntries(
        Map.entry("aimbot-v1", new CheckInfo(Material.SPYGLASS, "Inhuman aim: snaps, overly smooth rotation curves and sub-human precision.")),
        Map.entry("triggerbot", new CheckInfo(Material.TRIPWIRE_HOOK, "Attacks that land the instant the crosshair reaches a target.")),
        Map.entry("autototem", new CheckInfo(Material.TOTEM_OF_UNDYING, "Offhand totem swaps faster than a human can react.")),
        Map.entry("reach", new CheckInfo(Material.TRIDENT, "Hits from beyond vanilla reach, compensated for ping and movement.")),
        Map.entry("velocity", new CheckInfo(Material.SLIME_BALL, "Knockback the client ignored or reduced after acknowledging it.")),
        Map.entry("criticals", new CheckInfo(Material.NETHER_STAR, "Critical hits without the fall that vanilla requires.")),
        Map.entry("autoclicker", new CheckInfo(Material.STONE_BUTTON, "Click timing too fast or too regular to be human.")),
        Map.entry("killaura", new CheckInfo(Material.NETHERITE_SWORD, "Multi-target and out-of-view attacks typical of aura cheats.")),
        Map.entry("sprint", new CheckInfo(Material.LEATHER_BOOTS, "Sprint state that contradicts the player's movement.")),
        Map.entry("timer", new CheckInfo(Material.CLOCK, "Game speed manipulation: more movement packets than time allows.")),
        Map.entry("mace-spoof", new CheckInfo(material("MACE", Material.IRON_SHOVEL), "Mace smash damage from a fall that never happened.")),
        Map.entry("mace-nofall", new CheckInfo(Material.FEATHER, "Avoiding fall damage after mace smash attacks.")),
        Map.entry("mace-swap", new CheckInfo(Material.HOPPER, "Automatic swap to the mace on the hit tick (attribute swap).")),
        Map.entry("crystal-aura", new CheckInfo(Material.END_CRYSTAL, "Automated crystal placing and breaking.")),
        Map.entry("anchor-aura", new CheckInfo(Material.RESPAWN_ANCHOR, "Automated respawn anchor detonation cadence.")),
        Map.entry("bed-aura", new CheckInfo(Material.RED_BED, "Automated bed explosion cadence in the Nether and End.")),
        Map.entry("bow-manipulation", new CheckInfo(Material.BOW, "Fast bow, instant charge and suspicious projectile accuracy.")),
        Map.entry("inventory-cleaner", new CheckInfo(Material.CHEST, "Automated inventory sorting and dropping during combat.")),
        Map.entry("auto-weapon", new CheckInfo(Material.IRON_AXE, "Switching to the best weapon exactly on the attack tick.")),
        Map.entry("hitbox-expand", new CheckInfo(Material.ARMOR_STAND, "Hits that only land on an enlarged hitbox.")),
        Map.entry("auto-armor", new CheckInfo(Material.DIAMOND_CHESTPLATE, "Automated armor equipping and anti-break swaps.")),
        Map.entry("prediction", new CheckInfo(Material.ELYTRA, "Movement no legitimate input explains: speed, fly, jesus, step, no-slow, elytra, anti-knockback.")),
        Map.entry("groundspoof", new CheckInfo(Material.GRASS_BLOCK, "On-ground flag that contradicts verified movement (NoFall); the avoided fall damage is applied.")),
        Map.entry("badpackets", new CheckInfo(Material.BARRIER, "Packets a vanilla client never sends: impossible pitch, invalid positions, self-attacks.")),
        Map.entry("fastbreak", new CheckInfo(Material.DIAMOND_PICKAXE, "Blocks broken faster than the tool, enchantments and effects allow.")),
        Map.entry("place", new CheckInfo(Material.SCAFFOLDING, "Impossible placements: far, hidden face, not looking, air-place. Catches scaffold.")));

    /** Materials newer than the oldest supported server are looked up by name. */
    private static Material material(String name, Material fallback) {
        Material material = Material.matchMaterial(name);
        return material == null ? fallback : material;
    }

    static CheckInfo of(String checkId) {
        return INFO.getOrDefault(checkId, DEFAULT);
    }

    /** Icon for a check category tile. */
    static Material categoryIcon(String category) {
        return switch (category) {
            case "COMBAT" -> Material.DIAMOND_SWORD;
            case "MOVEMENT" -> Material.FEATHER;
            case "PACKET" -> Material.REPEATER;
            case "WORLD" -> Material.GRASS_BLOCK;
            case "INVENTORY" -> Material.CHEST;
            default -> Material.BOOK;
        };
    }
}
