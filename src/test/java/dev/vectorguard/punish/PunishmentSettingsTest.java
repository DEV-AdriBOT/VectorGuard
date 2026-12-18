package dev.vectorguard.punish;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PunishmentSettingsTest {
    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    private static final String GLOBAL = """
        punishments:
          alert-vl: 2.5
          setback-vl: 6.0
          punish-vl: 12.0
          punish-command: "kick %player% Unfair combat behavior detected by VectorGuard."
        """;

    @Test
    void withoutOverrideEverythingComesFromGlobal() throws Exception {
        YamlConfiguration config = yaml(GLOBAL);
        PunishmentSettings settings = PunishmentSettings.resolve(config.getConfigurationSection("punishments"), null);
        assertEquals(new PunishmentSettings(2.5, 6.0, 12.0,
            List.of("kick %player% Unfair combat behavior detected by VectorGuard.")), settings);
    }

    @Test
    void overrideReplacesOnlyTheKeysItSets() throws Exception {
        YamlConfiguration config = yaml(GLOBAL + """
            checks:
              combat:
                reach:
                  punishments:
                    punish-vl: 20.0
            """);
        PunishmentSettings settings = PunishmentSettings.resolve(config.getConfigurationSection("punishments"),
            config.getConfigurationSection("checks.combat.reach.punishments"));
        assertEquals(2.5, settings.alertVl());
        assertEquals(6.0, settings.setbackVl());
        assertEquals(20.0, settings.punishVl());
        assertEquals(1, settings.commands().size());
    }

    @Test
    void supportsSeveralCommandsAndPlaceholders() throws Exception {
        YamlConfiguration config = yaml(GLOBAL + """
            override:
              punish-command:
                - "/kick %player% %check% %vl%"
                - ""
                - "say %player%"
            """);
        PunishmentSettings settings = PunishmentSettings.resolve(config.getConfigurationSection("punishments"),
            config.getConfigurationSection("override"));
        assertEquals(List.of("kick Steve Reach 12.35", "say Steve"), settings.render("Steve", "Reach", 12.345));
    }

    @Test
    void missingGlobalSectionFallsBackToBuiltInDefaults() {
        PunishmentSettings settings = PunishmentSettings.resolve(null, null);
        assertEquals(5.0, settings.alertVl());
        assertEquals(9.0, settings.setbackVl());
        assertEquals(15.0, settings.punishVl());
        assertEquals(List.of(PunishmentSettings.DEFAULT_COMMAND), settings.commands());
    }
}
