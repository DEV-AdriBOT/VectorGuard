package dev.vectorguard.check.movement;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.PredictionResult;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Flags an on-ground flag that contradicts the predicted movement, and undoes NoFall.
 *
 * The server takes fall damage and some combat rules from the client's on-ground flag. NoFall
 * claims ground in mid-air; some criticals and anti-hunger cheats deny ground while standing. Only
 * packets whose movement matched a legitimate prediction are judged, so the predicted ground state
 * is trustworthy: a mismatch can only come from the flag itself.
 *
 * A player who spoofed ground during a fall never took the fall damage, because the server reset its
 * fall distance at every spoofed packet. When the engine sees that fall actually land, the damage
 * vanilla would have dealt is applied (as fall damage, so armor, Feather Falling and effects count).
 */
public final class GroundSpoofCheck extends Check {
    private static final Attribute SAFE_FALL_DISTANCE = attribute("safe_fall_distance");
    private static final Attribute FALL_DAMAGE_MULTIPLIER = attribute("fall_damage_multiplier");

    private final Set<UUID> spoofedThisFall = ConcurrentHashMap.newKeySet();

    private double claimGroundEvidence = 1.0D;
    private double denyGroundEvidence = 0.5D;
    private boolean applyFallDamage = true;

    public GroundSpoofCheck(VectorGuardPlugin plugin) {
        super(plugin, "groundspoof", "GroundSpoof", CheckCategory.MOVEMENT);
    }

    @Override
    public boolean pausesOnLowTps() {
        return false;
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        claimGroundEvidence = thresholds.getDouble("claim-ground-evidence", 1.0D);
        denyGroundEvidence = thresholds.getDouble("deny-ground-evidence", 0.5D);
        applyFallDamage = thresholds.getBoolean("apply-fall-damage", true);
    }

    @Override
    public void onMovement(Player player, PlayerData data, PredictionResult result, long tick) {
        if (!result.judged() || result.failed()) {
            return;
        }
        UUID uniqueId = player.getUniqueId();

        if (result.landedFallDistance() > 0.0D && spoofedThisFall.remove(uniqueId) && applyFallDamage) {
            applyFallDamage(player, result.landedFallDistance());
        }
        if (result.predictedOnGround()) {
            spoofedThisFall.remove(uniqueId);
        }

        if (result.clientOnGround() == result.predictedOnGround() || result.settling()) {
            return;
        }
        boolean claimsGround = result.clientOnGround();
        // Only a contradiction the world itself confirms counts: claiming ground needs a real fall with
        // nothing under the feet, denying ground needs a block right there.
        if (claimsGround && (!result.falling() || result.groundBelow())) {
            return;
        }
        if (!claimsGround && !result.groundBelow()) {
            return;
        }
        if (claimsGround) {
            spoofedThisFall.add(uniqueId);
        }
        fail(player, data, claimsGround ? claimGroundEvidence : denyGroundEvidence, String.format(Locale.ROOT,
            "type=%s offset=%.5f input=%s",
            claimsGround ? "nofall" : "no-ground", result.offset(), result.input()));
    }

    /** LivingEntity.calculateFallDamage: ceil((distance - safe distance) * multiplier). */
    private void applyFallDamage(Player player, double fallDistance) {
        if (player.getGameMode().name().equals("CREATIVE") || player.getGameMode().name().equals("SPECTATOR")
            || player.getAllowFlight() || plugin.getExemptionManager().isExempt(player, this)) {
            return;
        }
        double safe = value(player, SAFE_FALL_DISTANCE, 3.0D);
        double multiplier = value(player, FALL_DAMAGE_MULTIPLIER, 1.0D);
        double damage = Math.ceil((fallDistance - safe) * multiplier);
        if (damage <= 0.0D) {
            return;
        }
        try {
            player.damage(damage, DamageSource.builder(DamageType.FALL).build());
        } catch (Throwable olderApi) {
            player.damage(damage);
        }
        plugin.getDebugManager().publishDebug(player, getDisplayName(), String.format(Locale.ROOT,
            "nofall-corrected fall=%.2f damage=%.1f", fallDistance, damage));
    }

    private static double value(Player player, Attribute attribute, double fallback) {
        if (attribute == null) {
            return fallback;
        }
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }

    private static Attribute attribute(String key) {
        for (String candidate : new String[] {key, "generic." + key}) {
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

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        spoofedThisFall.remove(uniqueId);
    }
}
