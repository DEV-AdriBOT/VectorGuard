package dev.vectorguard.movement.bukkit;

import dev.vectorguard.movement.physics.PhysicsEnvironment;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Reads the server-side values the client's movement depends on. Attributes and effects are looked
 * up by key so the same jar works across 1.20.5 ("generic.*" keys) and 1.21.3+ (plain keys).
 */
public final class EnvironmentSampler {
    private static final Attribute MOVEMENT_SPEED = attribute("movement_speed");
    private static final Attribute JUMP_STRENGTH = attribute("jump_strength");
    private static final Attribute GRAVITY = attribute("gravity");
    private static final Attribute STEP_HEIGHT = attribute("step_height");
    private static final Attribute SNEAKING_SPEED = attribute("sneaking_speed");
    private static final Attribute MOVEMENT_EFFICIENCY = attribute("movement_efficiency");
    private static final Attribute SCALE = attribute("scale");
    private static final Attribute WATER_MOVEMENT_EFFICIENCY = attribute("water_movement_efficiency");

    private static final PotionEffectType JUMP_BOOST = effect("jump_boost");
    private static final PotionEffectType LEVITATION = effect("levitation");
    private static final PotionEffectType SLOW_FALLING = effect("slow_falling");
    private static final PotionEffectType DOLPHINS_GRACE = effect("dolphins_grace");

    private EnvironmentSampler() {
    }

    public static PhysicsEnvironment sample(Player player) {
        PhysicsEnvironment vanilla = PhysicsEnvironment.VANILLA;
        return new PhysicsEnvironment(
            movementSpeedWithoutSprint(player),
            value(player, JUMP_STRENGTH, vanilla.jumpStrength()),
            value(player, GRAVITY, vanilla.gravity()),
            value(player, STEP_HEIGHT, vanilla.stepHeight()),
            value(player, SNEAKING_SPEED, vanilla.sneakingSpeed()),
            value(player, MOVEMENT_EFFICIENCY, vanilla.movementEfficiency()),
            value(player, SCALE, vanilla.scale()),
            amplifier(player, JUMP_BOOST),
            amplifier(player, LEVITATION),
            amplifier(player, SLOW_FALLING) >= 0,
            unsupportedReason(player),
            value(player, WATER_MOVEMENT_EFFICIENCY, vanilla.waterMovementEfficiency()),
            amplifier(player, DOLPHINS_GRACE) >= 0,
            player.getAllowFlight(),
            // Bukkit reports the flying speed doubled (0.1 for vanilla's 0.05)
            player.getFlySpeed() / 2.0F,
            canGlide(player),
            isType(player.getInventory().getBoots(), "LEATHER_BOOTS"),
            player.getWorld().getEnvironment() == World.Environment.NETHER);
    }

    /** States the engine does not simulate. */
    private static String unsupportedReason(Player player) {
        if (player.isDead()) return "dead";
        if (player.getGameMode() == GameMode.SPECTATOR) return "spectator";
        if (player.isInsideVehicle()) return "vehicle";
        if (player.isRiptiding()) return "riptide";
        if (player.isSleeping()) return "sleeping";
        return null;
    }

    /** An elytra (or, on 1.21.2+, any item with the glider component) worn in the chest slot that is not broken. */
    private static boolean canGlide(Player player) {
        ItemStack chest = player.getInventory().getChestplate();
        if (chest == null || chest.getType().isAir()) {
            return false;
        }
        ItemMeta meta = chest.getItemMeta();
        boolean glider = chest.getType().name().equals("ELYTRA");
        if (!glider && meta != null) {
            try {
                glider = meta.isGlider();
            } catch (Throwable olderApi) {
                glider = false;
            }
        }
        if (!glider) {
            return false;
        }
        // An elytra stops working one durability point before breaking.
        if (meta instanceof Damageable damageable && chest.getType().getMaxDurability() > 0) {
            return damageable.getDamage() < chest.getType().getMaxDurability() - 1;
        }
        return true;
    }

    private static boolean isType(ItemStack item, String name) {
        return item != null && item.getType().name().equals(name);
    }

    /**
     * The client applies the sprint modifier itself when it starts sprinting, so the value the
     * engine needs is the attribute computed without it. Falls back to dividing it out on servers
     * whose API has no modifier keys.
     */
    private static double movementSpeedWithoutSprint(Player player) {
        AttributeInstance instance = MOVEMENT_SPEED == null ? null : player.getAttribute(MOVEMENT_SPEED);
        if (instance == null) {
            return PhysicsEnvironment.VANILLA.movementSpeed();
        }
        try {
            double base = instance.getBaseValue();
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (modifier.getOperation() == AttributeModifier.Operation.ADD_NUMBER && !isSprint(modifier)) {
                    base += modifier.getAmount();
                }
            }
            double value = base;
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (modifier.getOperation() == AttributeModifier.Operation.ADD_SCALAR && !isSprint(modifier)) {
                    value += base * modifier.getAmount();
                }
            }
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_SCALAR_1 && !isSprint(modifier)) {
                    value *= 1.0D + modifier.getAmount();
                }
            }
            return Math.max(0.0D, Math.min(1024.0D, value));
        } catch (Throwable legacyApi) {
            double value = instance.getValue();
            return player.isSprinting() ? value / (1.0D + 0.3F) : value;
        }
    }

    private static boolean isSprint(AttributeModifier modifier) {
        return modifier.getKey().getKey().equals("sprinting");
    }

    private static double value(Player player, Attribute attribute, double fallback) {
        if (attribute == null) {
            return fallback;
        }
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }

    private static int amplifier(Player player, PotionEffectType type) {
        if (type == null) {
            return -1;
        }
        PotionEffect effect = player.getPotionEffect(type);
        return effect == null ? -1 : effect.getAmplifier();
    }

    private static Attribute attribute(String key) {
        for (String candidate : new String[] {key, "generic." + key, "player." + key}) {
            try {
                Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(candidate));
                if (attribute != null) {
                    return attribute;
                }
            } catch (Throwable ignored) {
                // Older registries throw for unknown keys.
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static PotionEffectType effect(String key) {
        try {
            return PotionEffectType.getByKey(NamespacedKey.minecraft(key));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
