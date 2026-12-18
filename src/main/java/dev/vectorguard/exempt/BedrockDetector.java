package dev.vectorguard.exempt;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Logger;

/** Optional backend APIs. Only called on join or reload, never in the packet loop. */
final class BedrockDetector {
    private BedrockDetector() {}

    static Predicate<UUID> discover(Logger log) {
        return provider("floodgate", "org.geysermc.floodgate.api.FloodgateApi",
            "getInstance", "isFloodgatePlayer", log)
            .or(provider("Geyser-Spigot", "org.geysermc.geyser.api.GeyserApi",
                "api", "connectionByUuid", log));
    }

    private static Predicate<UUID> provider(String name, String type, String getter, String lookup, Logger log) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin(name);
        if (plugin == null || !plugin.isEnabled()) {
            return id -> false;
        }
        try {
            Class<?> api = Class.forName(type, true, plugin.getClass().getClassLoader());
            Method method = api.getMethod(lookup, UUID.class);
            Object instance = api.getMethod(getter).invoke(null);
            return id -> confirmed(instance, method, id, log);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            log.warning("Cannot initialize " + name + " Bedrock detection: " + e);
            return id -> false;
        }
    }

    static boolean confirmed(Object instance, Method method, UUID id, Logger log) {
        try {
            Object result = method.invoke(instance, id);
            return result instanceof Boolean found ? found : result != null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            log.warning("Bedrock lookup failed for " + id + ": " + e);
            return false;
        }
    }
}
