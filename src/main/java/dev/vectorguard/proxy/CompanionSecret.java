package dev.vectorguard.proxy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * The proxy side's settings file, {@code vectorguard-proxy.properties} in the plugin's data folder.
 * A random secret is written on first start; copy it to {@code proxy.secret} in every backend's config.yml.
 */
public final class CompanionSecret {
    public static final String FILE = "vectorguard-proxy.properties";

    private CompanionSecret() {
    }

    /** Reads the secret, creating the file with a new one if needed. Returns it and whether it was just created. */
    public static String[] loadOrCreate(Path dataFolder) throws IOException {
        Files.createDirectories(dataFolder);
        Path file = dataFolder.resolve(FILE);
        Properties properties = new Properties();
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                properties.load(in);
            }
        }
        String secret = properties.getProperty("secret", "").trim();
        if (!secret.isEmpty()) {
            return new String[] {secret, "existing"};
        }
        secret = ProxyMessage.generateSecret();
        properties.setProperty("secret", secret);
        try (OutputStream out = Files.newOutputStream(file)) {
            properties.store(out, "VectorGuard proxy companion. Put the same secret in proxy.secret of every backend's config.yml.");
        }
        return new String[] {secret, "created"};
    }
}
