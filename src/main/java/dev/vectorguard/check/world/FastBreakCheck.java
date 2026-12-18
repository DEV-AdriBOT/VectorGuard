package dev.vectorguard.check.world;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects blocks broken faster than the player's tool, enchantments and effects allow (FastBreak,
 * SpeedMine, instant-break exploits).
 *
 * Digging starts with the server's own start-digging event; the block's break speed for this player
 * is then added once per server tick, as vanilla's validation does. Vanilla accepts a finish at 70%
 * progress; this check expects the full 100% minus a configurable allowance for tick jitter, which
 * still catches the common 1.2x-1.3x speed-mine settings that slip through vanilla. The break is judged
 * inside the server's break event, so prevention can cancel it before the block is gone.
 */
public final class FastBreakCheck extends Check {
    private final Map<UUID, BreakProgress> digs = new ConcurrentHashMap<>();

    private double requiredProgress = 1.0D;
    private int leniencyTicks = 2;
    private int pingCutoffMs = 400;

    public FastBreakCheck(VectorGuardPlugin plugin) {
        super(plugin, "fastbreak", "FastBreak", CheckCategory.WORLD);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        requiredProgress = thresholds.getDouble("required-progress", 1.0D);
        leniencyTicks = thresholds.getInt("leniency-ticks", 2);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
    }

    private boolean ignored(Player player) {
        return !isEnabled() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
            || plugin.getExemptionManager().isExempt(player, this);
    }

    /** The server's start-digging event. */
    public void start(Player player, Block block, boolean instant) {
        BreakProgress dig = digs.computeIfAbsent(player.getUniqueId(), id -> new BreakProgress());
        if (instant) {
            dig.cancel();
            return;
        }
        dig.start(block.getX(), block.getY(), block.getZ());
    }

    public void abort(Player player) {
        BreakProgress dig = digs.get(player.getUniqueId());
        if (dig != null) {
            dig.cancel();
        }
    }

    /**
     * The server's break event. Returns why the break came too early (and flags it), or null when it is
     * legitimate.
     */
    public String judgeBreak(Player player, Block block) {
        if (ignored(player)) {
            return null;
        }
        BreakProgress dig = digs.get(player.getUniqueId());
        double speed = block.getBreakSpeed(player);
        if (speed >= 1.0D || block.getType().isAir()) {
            return null;
        }
        PlayerData data = plugin.getPlayerDataManager().getOrCreate(player);
        if (dig == null || !dig.isAt(block.getX(), block.getY(), block.getZ())) {
            // Finishing a block that was never started.
            String verdict = String.format(Locale.ROOT, "type=unstarted block=%s", block.getType());
            fail(player, data, 1.5D, verdict);
            return verdict;
        }
        boolean early = !isLatencyUnsafe(player, data, pingCutoffMs) && dig.finishedTooEarly(speed, requiredProgress, leniencyTicks);
        String verdict = null;
        if (early) {
            double expectedTicks = Math.ceil(requiredProgress / Math.max(1.0E-6D, speed));
            double ratio = expectedTicks / (dig.ticks() + 1);
            verdict = String.format(Locale.ROOT, "type=speed block=%s progress=%.2f ticks=%d expected=%.0f (%.2fx)",
                block.getType(), dig.progress() + speed, dig.ticks() + 1, expectedTicks, ratio);
            fail(player, data, Math.min(3.0D, ratio), verdict);
        }
        dig.cancel();
        return verdict;
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        BreakProgress dig = digs.get(player.getUniqueId());
        if (dig == null || !dig.isActive()) {
            return;
        }
        Block block = player.getWorld().getBlockAt(dig.x(), dig.y(), dig.z());
        if (block.getType().isAir()) {
            dig.cancel();
            return;
        }
        dig.tick(block.getBreakSpeed(player));
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        digs.remove(uniqueId);
    }
}
