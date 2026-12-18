package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.analytics.RotationAnalyticsEngine;
import dev.vectorguard.analytics.model.AimError;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TriggerBotCheck extends Check {
    private static final class TriggerState {
        private int alignedEntityId = Integer.MIN_VALUE;
        private long alignedSinceTick = -1L;
        private final Deque<Integer> reactionTicks = new ArrayDeque<>();
    }

    private final RotationAnalyticsEngine analytics = new RotationAnalyticsEngine();
    private final Map<UUID, TriggerState> states = new ConcurrentHashMap<>();

    private double rayDistance;
    private double alignmentErrorMax;
    private int reactionTicksMax;
    private int repeatedReactionThreshold;
    private int reactionSampleSize;
    private int minCpsForAmplifier;

    // Hardened detection
    private static final long MIN_SESSION_TICKS = 60;
    private static final int MIN_ATTACKS_BEFORE_CHECK = 3;
    private static final int PING_CUTOFF = 300;

    public TriggerBotCheck(VectorGuardPlugin plugin) {
        super(plugin, "triggerbot", "TriggerBot", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        rayDistance = readDouble(thresholds, "ray-distance", 6.0D);
        alignmentErrorMax = readDouble(thresholds, "alignment-error-max", 1.75D);
        reactionTicksMax = readInt(thresholds, "reaction-ticks-max", 1);
        repeatedReactionThreshold = readInt(thresholds, "repeated-reaction-threshold", 4);
        reactionSampleSize = readInt(thresholds, "reaction-sample-size", 8);
        minCpsForAmplifier = readInt(thresholds, "min-cps-for-amplifier", 9);
    }

    @Override
    public void onRotationPacket(Player player, PlayerData data, float yaw, float pitch, long timestampMillis, long tick) {
        TriggerState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new TriggerState());

        // Construct direction from the packet's yaw/pitch (not server-side state)
        // to avoid race between packet processing and server state update
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        Vector direction = new Vector(
            -Math.sin(yawRad) * Math.cos(pitchRad),
            -Math.sin(pitchRad),
            Math.cos(yawRad) * Math.cos(pitchRad)
        );
        RayTraceResult result = player.getWorld().rayTraceEntities(
            player.getEyeLocation(),
            direction,
            rayDistance,
            0.2D,
            entity -> entity != player
        );
        if (result == null || !(result.getHitEntity() instanceof Entity entity)) {
            state.alignedEntityId = Integer.MIN_VALUE;
            state.alignedSinceTick = -1L;
            return;
        }

        int entityId = entity.getEntityId();
        if (entityId != state.alignedEntityId) {
            state.alignedEntityId = entityId;
            state.alignedSinceTick = tick;
        }
    }

    @Override
    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        // Gate: session minimum
        if (data.getSessionTicks(tick) < MIN_SESSION_TICKS) {
            return;
        }

        // Gate: minimum attacks
        if (data.getTotalAttacks() < MIN_ATTACKS_BEFORE_CHECK) {
            return;
        }

        // Gate: high ping
        if (isLatencyUnsafe(player, data, PING_CUTOFF)) {
            return;
        }

        // Gate: movement states that cause erratic aim
        if (player.isFlying() || player.isGliding() || player.isRiptiding() || player.isInsideVehicle() || player.isSwimming()) {
            return;
        }

        TriggerState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new TriggerState());

        long alignedTick = state.alignedEntityId == victim.getEntityId() ? state.alignedSinceTick : -1L;
        if (alignedTick < 0L) {
            return;
        }

        int reaction = (int) Math.max(0L, tick - alignedTick);
        state.reactionTicks.addLast(reaction);
        while (state.reactionTicks.size() > reactionSampleSize) {
            state.reactionTicks.removeFirst();
        }

        AimError error = analytics.computeAimError(player, victim);
        if (error.totalError() > alignmentErrorMax) {
            return;
        }

        int nearZeroCount = 0;
        for (int sample : state.reactionTicks) {
            if (sample <= reactionTicksMax) {
                nearZeroCount++;
            }
        }

        if (nearZeroCount < repeatedReactionThreshold) {
            return;
        }

        double cps = data.getCps(timestampMillis, 1000L);
        double evidence = 0.9D + (nearZeroCount * 0.2D);
        if (cps >= minCpsForAmplifier) {
            evidence += 0.4D;
        }

        String details = "reaction=" + reaction
            + ", repeated=" + nearZeroCount + "/" + state.reactionTicks.size()
            + ", err=" + format(error.totalError())
            + ", cps=" + format(cps);

        fail(player, data, evidence, details);
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        if (!player.isOnline()) {
            states.remove(player.getUniqueId());
        }
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        states.remove(uniqueId);
    }

    private int readInt(ConfigurationSection section, String key, int fallback) {
        return section == null ? fallback : section.getInt(key, fallback);
    }

    private double readDouble(ConfigurationSection section, String key, double fallback) {
        return section == null ? fallback : section.getDouble(key, fallback);
    }

    private String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
