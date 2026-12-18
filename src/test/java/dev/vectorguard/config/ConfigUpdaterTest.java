package dev.vectorguard.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigUpdaterTest {
    private static final Logger LOG = Logger.getLogger("test");

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    @Test
    void addsMissingSectionsAndKeysWithoutTouchingUserValues() throws Exception {
        YamlConfiguration user = yaml("""
            checks:
              combat:
                reach:
                  enabled: false
                  thresholds:
                    base-reach: 3.5
            punishments:
              alert-vl: 9.0
            """);
        YamlConfiguration defaults = yaml("""
            checks:
              combat:
                reach:
                  enabled: true
                  thresholds:
                    base-reach: 3.05
                    hard-cap: 3.65
                crystal-aura:
                  enabled: true
                  thresholds:
                    sample: 8
            punishments:
              alert-vl: 2.5
              setback-vl: 6.0
            """);

        List<String> added = ConfigUpdater.merge(user, defaults);

        assertEquals(List.of("checks.combat.reach.thresholds.hard-cap", "checks.combat.crystal-aura", "punishments.setback-vl"), added);
        assertFalse(user.getBoolean("checks.combat.reach.enabled"));
        assertEquals(3.5, user.getDouble("checks.combat.reach.thresholds.base-reach"));
        assertEquals(9.0, user.getDouble("punishments.alert-vl"));
        assertEquals(3.65, user.getDouble("checks.combat.reach.thresholds.hard-cap"));
        assertEquals(8, user.getInt("checks.combat.crystal-aura.thresholds.sample"));
    }

    @Test
    void keepsAUserValueThatReplacedASection() throws Exception {
        YamlConfiguration user = yaml("history: false\n");
        YamlConfiguration defaults = yaml("history:\n  enabled: true\n");
        assertTrue(ConfigUpdater.merge(user, defaults).isEmpty());
        assertFalse(user.getBoolean("history"));
    }

    @Test
    void updateWritesBackupVersionAndComments(@TempDir File dir) throws Exception {
        File file = new File(dir, "config.yml");
        Files.writeString(file.toPath(), "checks:\n  combat:\n    reach:\n      enabled: false\n", StandardCharsets.UTF_8);
        String jar = """
            config-version: 2
            checks:
              combat:
                reach:
                  enabled: true
                # Experimental
                bed-aura:
                  enabled: false
            """;

        List<String> added = ConfigUpdater.update(file, stream(jar), LOG);

        assertEquals(List.of("checks.combat.bed-aura"), added);
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
        assertEquals(2, saved.getInt("config-version"));
        assertFalse(saved.getBoolean("checks.combat.reach.enabled"));
        assertTrue(Files.readString(file.toPath()).contains("# Experimental"));
        File[] backups = dir.listFiles((d, name) -> name.startsWith("config.yml.") && name.endsWith(".bak"));
        assertEquals(1, backups.length);
        assertTrue(Files.readString(backups[0].toPath()).contains("enabled: false"));
    }

    @Test
    void upToDateFileIsLeftAlone(@TempDir File dir) throws Exception {
        File file = new File(dir, "config.yml");
        Files.writeString(file.toPath(), "config-version: 2\na: 1\n", StandardCharsets.UTF_8);
        assertTrue(ConfigUpdater.update(file, stream("config-version: 2\na: 5\n"), LOG).isEmpty());
        assertEquals(1, dir.listFiles().length);
    }

    @Test
    void invalidYamlIsNeverOverwritten(@TempDir File dir) throws Exception {
        File file = new File(dir, "config.yml");
        Files.writeString(file.toPath(), "a: [unclosed\n", StandardCharsets.UTF_8);
        assertTrue(ConfigUpdater.update(file, stream("a: 1\nb: 2\n"), LOG).isEmpty());
        assertEquals("a: [unclosed\n", Files.readString(file.toPath()));
    }

    @Test
    void devServerConfigGainsTheExplosiveChecks() throws Exception {
        File devConfig = new File("run/plugins/VectorGuard/config.yml");
        if (!devConfig.exists()) {
            return;
        }
        YamlConfiguration user = YamlConfiguration.loadConfiguration(devConfig);
        try (InputStream jar = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(jar, StandardCharsets.UTF_8));
            List<String> added = ConfigUpdater.merge(user, defaults);
            for (String check : List.of("crystal-aura", "bed-aura", "anchor-aura")) {
                assertTrue(user.isConfigurationSection("checks.combat." + check), check + " missing after merge: " + added);
            }
        }
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
