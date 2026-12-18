package dev.vectorguard.check.packet;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.MovementPacket;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Packets a vanilla client never sends.
 *
 * - pitch: looking further up or down than 90 degrees (the client clamps it).
 * - position: non-finite or out-of-world coordinates (crash and exploit attempts).
 * - self-attack: attacking one's own entity (used by some criticals and damage exploits).
 * - slot: selecting the hotbar slot that is already selected (the client only sends changes;
 *   seen with auto-weapon and inventory exploits).
 * - flight: switching on creative flight without being allowed to fly.
 */
public final class BadPacketsCheck extends Check {
    private static final double WORLD_LIMIT = 3.0E7D;
    private static final double HEIGHT_LIMIT = 2.0E7D;

    private final Map<UUID, Integer> lastSlot = new ConcurrentHashMap<>();

    private boolean checkDuplicateSlot = true;

    public BadPacketsCheck(VectorGuardPlugin plugin) {
        super(plugin, "badpackets", "BadPackets", CheckCategory.PACKET);
    }

    @Override
    public boolean pausesOnLowTps() {
        return false;
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        checkDuplicateSlot = thresholds.getBoolean("duplicate-slot", true);
    }

    @Override
    public void onMovementPacket(Player player, PlayerData data, MovementPacket packet, long tick) {
        if (packet.hasRotation() && (!Float.isFinite(packet.pitch()) || Math.abs(packet.pitch()) > 90.0F
            || !Float.isFinite(packet.yaw()))) {
            fail(player, data, 5.0D, String.format(Locale.ROOT, "type=pitch pitch=%.3f yaw=%.3f", packet.pitch(), packet.yaw()));
        }
        if (packet.hasPosition() && (!Double.isFinite(packet.x()) || !Double.isFinite(packet.y()) || !Double.isFinite(packet.z())
            || Math.abs(packet.x()) > WORLD_LIMIT || Math.abs(packet.z()) > WORLD_LIMIT || Math.abs(packet.y()) > HEIGHT_LIMIT)) {
            fail(player, data, 5.0D, String.format(Locale.ROOT, "type=position x=%s y=%s z=%s", packet.x(), packet.y(), packet.z()));
        }
    }

    @Override
    public void onAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
        if (entityId == player.getEntityId()) {
            fail(player, data, 5.0D, "type=self-attack");
        }
    }

    @Override
    public void onHeldItemChangePacket(Player player, PlayerData data, int slot, long timestampMillis, long tick) {
        Integer previous = lastSlot.put(player.getUniqueId(), slot);
        if (checkDuplicateSlot && previous != null && previous == slot) {
            fail(player, data, 1.0D, "type=slot slot=" + slot);
        }
        if (slot < 0 || slot > 8) {
            fail(player, data, 5.0D, "type=slot-range slot=" + slot);
        }
    }

    @Override
    public void onAbilitiesPacket(Player player, PlayerData data, boolean flying, long tick) {
        if (flying && !player.getAllowFlight()) {
            fail(player, data, 1.0D, "type=flight");
        }
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        lastSlot.remove(uniqueId);
    }
}
