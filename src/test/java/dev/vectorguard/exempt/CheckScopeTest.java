package dev.vectorguard.exempt;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckScopeTest {
    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text);
        return config;
    }

    private static final String GLOBAL = """
        worlds:
          mode: exclude
          list: [Minigames]
        gamemodes: [SURVIVAL, ADVENTURE]
        checks:
          combat:
            reach: {}
            timer:
              worlds:
                mode: include
                list: [pvp]
            velocity:
              gamemodes: []
        """;

    @Test
    void globalExcludeAndGamemodes() throws Exception {
        YamlConfiguration config = yaml(GLOBAL);
        CheckScope scope = CheckScope.resolve(config, config.getConfigurationSection("checks.combat.reach"));
        assertTrue(scope.allows("world", "SURVIVAL"));
        assertFalse(scope.allows("minigames", "SURVIVAL"));
        assertFalse(scope.allows("world", "CREATIVE"));
    }

    @Test
    void perCheckWorldsReplaceGlobalWorldsOnly() throws Exception {
        YamlConfiguration config = yaml(GLOBAL);
        CheckScope scope = CheckScope.resolve(config, config.getConfigurationSection("checks.combat.timer"));
        assertTrue(scope.allows("PVP", "adventure"));
        assertFalse(scope.allows("world", "SURVIVAL"));
        assertFalse(scope.allows("pvp", "CREATIVE"));
    }

    @Test
    void emptyPerCheckGamemodesMeansAll() throws Exception {
        YamlConfiguration config = yaml(GLOBAL);
        CheckScope scope = CheckScope.resolve(config, config.getConfigurationSection("checks.combat.velocity"));
        assertTrue(scope.allows("world", "CREATIVE"));
        assertFalse(scope.allows("minigames", "CREATIVE"));
    }

    @Test
    void bareListExcludesAndMissingConfigAllowsEverything() throws Exception {
        YamlConfiguration config = yaml("worlds: [lobby]\n");
        CheckScope scope = CheckScope.resolve(config, null);
        assertFalse(scope.allows("lobby", "SURVIVAL"));
        assertTrue(scope.allows("world", "SPECTATOR"));
        assertTrue(CheckScope.resolve(yaml(""), null).allows("any", "CREATIVE"));
    }
}
