package dev.vectorguard.util;

import org.bukkit.Bukkit;

import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class VersionCompat {
    private static final Pattern RELEASE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{1,2}))?");
    private static String version = "unknown";

    private VersionCompat() {
    }

    public static void init(Logger logger) {
        version = Bukkit.getMinecraftVersion();
        logger.info("[VersionCompat] Server Minecraft version: " + version);
    }

    public static String getVersionString() {
        return version;
    }

    public static boolean isSupported() {
        return isSupportedRelease(version);
    }

    static boolean isSupportedRelease(String version) {
        var matcher = RELEASE.matcher(version);
        if (!matcher.matches()) return false;
        int major = Integer.parseInt(matcher.group(1));
        int minor = Integer.parseInt(matcher.group(2));
        int patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
        return (major == 1 && (minor == 20 || (minor == 21 && patch <= 11)))
            || (major == 26 && minor >= 1 && minor <= 4 && patch <= (minor == 1 ? 2 : 0));
    }
}
