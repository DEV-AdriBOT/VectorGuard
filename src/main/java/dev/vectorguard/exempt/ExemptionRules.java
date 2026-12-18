package dev.vectorguard.exempt;

import java.util.function.Predicate;

/** Pure rules behind the central check gate, kept free of Bukkit so they can be tested. */
public final class ExemptionRules {
    public static final String BYPASS_PERMISSION = "vectorguard.bypass";

    public enum Event { JOIN, TELEPORT, RESPAWN, WORLD_CHANGE, GAMEMODE_CHANGE }

    public record Settings(boolean bypassEnabled, long joinMs, long teleportMs, long respawnMs,
                           long worldChangeMs, long gamemodeChangeMs, double minTps) {
        public long windowFor(Event event) {
            return switch (event) {
                case JOIN -> joinMs;
                case TELEPORT -> teleportMs;
                case RESPAWN -> respawnMs;
                case WORLD_CHANGE -> worldChangeMs;
                case GAMEMODE_CHANGE -> gamemodeChangeMs;
            };
        }
    }

    private ExemptionRules() {
    }

    /** A new window never shortens one that is already running. */
    public static long extend(long currentUntilMillis, long nowMillis, long windowMs) {
        if (windowMs <= 0) {
            return currentUntilMillis;
        }
        return Math.max(currentUntilMillis, nowMillis + windowMs);
    }

    public static boolean isActive(long untilMillis, long nowMillis) {
        return nowMillis < untilMillis;
    }

    public static boolean isPausedByTps(double tps, double minTps) {
        return minTps > 0.0D && tps < minTps;
    }

    public static boolean bypasses(Predicate<String> hasPermission, String checkId) {
        return hasPermission.test(BYPASS_PERMISSION) || hasPermission.test(BYPASS_PERMISSION + "." + checkId);
    }

    /** Ender pearls and chorus fruit are combat moves; exempting after them would open a window to cheat in. */
    public static boolean isCombatTeleport(String causeName) {
        return causeName.equals("ENDER_PEARL") || causeName.equals("CHORUS_FRUIT") || causeName.equals("CONSUMABLE_EFFECT");
    }
}
