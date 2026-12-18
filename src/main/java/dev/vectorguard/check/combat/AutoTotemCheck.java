package dev.vectorguard.check.combat;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.Check;
import dev.vectorguard.check.CheckCategory;
import dev.vectorguard.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AutoTotemCheck extends Check {
    private static final class TotemState {
        private boolean initialized;
        private boolean hadTotem;
        private final Deque<Long> suspiciousSwaps = new ArrayDeque<>();
    }

    private final Map<UUID, TotemState> states = new ConcurrentHashMap<>();

    private long lethalWindowMs;
    private long popWindowMs;
    private long minHumanSwapMs;
    private int repeatedSuspiciousThreshold;
    private int minClicksAfterLethal;

    public AutoTotemCheck(VectorGuardPlugin plugin) {
        super(plugin, "autototem", "AutoTotem", CheckCategory.COMBAT);
    }

    @Override
    protected void onReload(ConfigurationSection thresholds) {
        lethalWindowMs = readLong(thresholds, "lethal-window-ms", 550L);
        popWindowMs = readLong(thresholds, "pop-window-ms", 500L);
        minHumanSwapMs = readLong(thresholds, "min-human-swap-ms", 100L);
        repeatedSuspiciousThreshold = readInt(thresholds, "repeated-suspicious-threshold", 3);
        minClicksAfterLethal = readInt(thresholds, "min-clicks-after-lethal", 2);
    }

    @Override
    public void onTick(Player player, PlayerData data, long tick) {
        // Exclude creative/spectator mode
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        TotemState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new TotemState());

        boolean hasTotemNow = player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
        if (!state.initialized) {
            state.initialized = true;
            state.hadTotem = hasTotemNow;
            return;
        }

        if (!state.hadTotem && hasTotemNow) {
            evaluateSwap(player, data, state);
        }

        state.hadTotem = hasTotemNow;
    }

    private void evaluateSwap(Player player, PlayerData data, TotemState state) {
        long now = System.currentTimeMillis();
        long sinceLethal = now - data.getLastLethalDamageMillis();
        long sincePop = now - data.getLastTotemPopMillis();

        boolean nearLethal = sinceLethal >= 0L && sinceLethal <= lethalWindowMs;
        boolean nearPop = sincePop >= 0L && sincePop <= popWindowMs;

        if (!nearLethal && !nearPop) {
            return;
        }

        int recentClicks = data.countInventoryClicksSince(now - lethalWindowMs);
        if (nearLethal && recentClicks < minClicksAfterLethal) {
            return;
        }

        long relevantDelta = nearLethal ? sinceLethal : sincePop;
        if (relevantDelta > minHumanSwapMs) {
            return;
        }

        state.suspiciousSwaps.addLast(now);
        while (!state.suspiciousSwaps.isEmpty() && now - state.suspiciousSwaps.peekFirst() > 120_000L) {
            state.suspiciousSwaps.removeFirst();
        }

        if (state.suspiciousSwaps.size() < repeatedSuspiciousThreshold) {
            return;
        }

        double consistencyBonus = Math.min(1.2D, state.suspiciousSwaps.size() * 0.15D);
        double evidence = 1.0D + consistencyBonus;

        String details = "delta=" + relevantDelta
            + "ms, near=" + (nearLethal ? "lethal" : "pop")
            + ", clicks=" + recentClicks
            + ", repeated=" + state.suspiciousSwaps.size();

        fail(player, data, evidence, details);
    }

    private int readInt(ConfigurationSection section, String key, int fallback) {
        return section == null ? fallback : section.getInt(key, fallback);
    }

    private long readLong(ConfigurationSection section, String key, long fallback) {
        return section == null ? fallback : section.getLong(key, fallback);
    }

    @Override
    public void onPlayerQuit(UUID uniqueId) {
        states.remove(uniqueId);
    }
}
