package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class ExplosiveCadenceCheck extends Check {
    public enum Kind {
        ANCHOR("anchor-aura", "AnchorAura"),
        BED("bed-aura", "BedAura");

        private final String id;
        private final String label;

        Kind(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private record Session(UUID world, DetonationCadence cadence) {}

    private final Kind kind;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private int sampleSize;
    private int maxGapTicks;
    private int maxSpreadTicks;
    private int pingCutoffMs;

    public ExplosiveCadenceCheck(VectorGuardPlugin plugin, Kind kind) {
        super(plugin, kind.id, kind.label, CheckCategory.COMBAT);
        this.kind = kind;
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        sessions.clear();
        int defaultGap = kind == Kind.ANCHOR ? 6 : 8;
        sampleSize = Math.clamp(thresholds == null ? 8 : thresholds.getInt("sample-size", 8), 4, 64);
        maxGapTicks = Math.clamp(thresholds == null ? defaultGap : thresholds.getInt("max-gap-ticks", defaultGap), 2, 20);
        maxSpreadTicks = Math.clamp(thresholds == null ? 1 : thresholds.getInt("max-spread-ticks", 1), 0, maxGapTicks - 1);
        pingCutoffMs = Math.max(0, thresholds == null ? 150 : thresholds.getInt("ping-cutoff-ms", 150));
    }

    @Override
    protected boolean defaultAlertOnly() {
        return true;
    }

    @Override
    public void onBlockDetonation(Player player, PlayerData data, Kind source, long tick) {
        if (kind != source) return;
        if (player.getGameMode() != GameMode.SURVIVAL || isLatencyUnsafe(player, data, pingCutoffMs)) {
            onPlayerQuit(player.getUniqueId());
            return;
        }
        World world = player.getWorld();
        UUID worldId = world.getUID();
        Session session = sessions.get(player.getUniqueId());
        if (session == null || !session.world().equals(worldId)) {
            session = new Session(worldId, new DetonationCadence(sampleSize, maxGapTicks, maxSpreadTicks));
            sessions.put(player.getUniqueId(), session);
        }
        if (session.cadence().record(tick)) {
            fail(player, data, 1.0, "regular-detonations=" + sampleSize + " max-gap=" + maxGapTicks + "t");
        }
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        sessions.remove(uniqueId);
    }
}
