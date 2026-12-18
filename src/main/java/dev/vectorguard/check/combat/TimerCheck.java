package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.TimerBalance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Detects Timer / game speed manipulation.
 *
 * Timer cheats increase the client's tick rate, sending more movement packets than
 * one per 50 ms. Instead of counting packets per second (which misfires when packets
 * arrive bunched after jitter), each packet earns 50 ms against the wall clock in a
 * {@link TimerBalance}. Delayed packets only repay the time spent waiting for them,
 * while a fast client builds a surplus that keeps growing.
 *
 * Detection based on analysis of:
 * - MeteorPlus TimerPlus.java (2x on ground, 1.5x in air)
 * - MeteorPlus Vulcan bypass (1.35x for 8-10 ticks, rest for 510-720 ticks)
 *
 * The balance is reset on join, teleport, world change, gamemode change, respawn and
 * server lag spikes, so the extra packets those cause never count.
 */
public final class TimerCheck extends Check {

    // Shared with the packet bridge, which feeds every player's balance.
    private static volatile TimerBalance.Settings settings = new TimerBalance.Settings(1000L, 3000L, 200L, 2000L);

    private int sessionMinTicks = 100;
    private int pingCutoffMs = 400;

    public TimerCheck(VectorGuardPlugin plugin) {
        super(plugin, "timer", "Timer", CheckCategory.PACKET);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        if (thresholds == null) return;
        sessionMinTicks = thresholds.getInt("session-min-ticks", 100);
        pingCutoffMs = thresholds.getInt("ping-cutoff-ms", 400);
        settings = new TimerBalance.Settings(
            thresholds.getLong("max-bank-ms", 1000L),
            thresholds.getLong("lag-credit-ms", 3000L),
            thresholds.getLong("tolerance-ms", 200L),
            thresholds.getLong("sustain-ms", 2000L));
    }

    public static TimerBalance.Settings settings() {
        return settings;
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        if (data.getSessionTicks(tick) < sessionMinTicks) return;
        if (player.getPing() > pingCutoffMs) return;
        if (!plugin.isLatencyStable(data)) {
            // Packets bunch up on an unstable connection; do not let that surplus count later.
            data.getTimerBalance().reset();
            return;
        }

        TimerBalance.Settings current = settings;
        long surplus = data.getTimerBalance().evaluate(System.currentTimeMillis(), current);
        if (surplus < 0) return;

        double evidence = 1.0 + Math.min(2.0, (surplus - current.toleranceMs()) / 250.0);
        fail(player, data, evidence, String.format(Locale.ROOT,
            "balance=%dms tolerance=%dms sustained>=%dms ping=%d",
            surplus, current.toleranceMs(), current.sustainMs(), player.getPing()));
    }
}
