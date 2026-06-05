package org.rankplugin.rankplugin.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsTest {

    private static Settings loadFrom(String yaml) {
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(new StringReader(yaml));
        Settings s = new Settings();
        s.load(cfg);
        return s;
    }

    @Test
    void parsesAllSections() {
        Settings s = loadFrom(String.join("\n",
                "language: ru",
                "database:",
                "  type: mysql",
                "  initial-points: 50",
                "points:",
                "  mode: elo",
                "  add: 7",
                "  subtract: 3",
                "  max: 1000",
                "  allow-negative: true",
                "  elo:",
                "    k-factor: 40",
                "anti-farm:",
                "  enabled: false",
                "  cooldown-seconds: 30",
                "killstreak:",
                "  enabled: true",
                "  rewards:",
                "    5: 10",
                "    10: 25"));

        assertEquals("ru", s.language);
        assertEquals("mysql", s.dbType);
        assertEquals(50, s.initialPoints);
        assertTrue(s.isEloMode());
        assertEquals(7, s.pointsAdd);
        assertEquals(3, s.pointsSubtract);
        assertEquals(1000, s.maxPoints);
        assertTrue(s.allowNegative);
        assertEquals(40, s.eloKFactor);
        assertFalse(s.antiFarmEnabled);
        assertEquals(30, s.antiFarmCooldownSeconds);
        assertEquals(10, s.killstreakRewards.get(5));
        assertEquals(25, s.killstreakRewards.get(10));
    }

    @Test
    void defaultsWhenEmpty() {
        Settings s = loadFrom("");
        assertEquals("en", s.language);
        assertEquals("sqlite", s.dbType);
        assertFalse(s.isEloMode());
        assertEquals(5, s.pointsAdd);
        assertEquals(-1, s.maxPoints);
    }

    @Test
    void clampRespectsBounds() {
        Settings s = loadFrom("points:\n  max: 500\n  allow-negative: false");
        assertEquals(0, s.clamp(-10), "negative not allowed -> floor at 0");
        assertEquals(500, s.clamp(99999), "capped at max");
        assertEquals(250, s.clamp(250), "within bounds unchanged");

        Settings neg = loadFrom("points:\n  max: -1\n  allow-negative: true");
        assertEquals(-10, neg.clamp(-10), "negatives allowed pass through");
        assertEquals(99999, neg.clamp(99999), "unlimited max passes through");
    }

    @Test
    void eloRewardsBeatingStrongerPlayers() {
        Settings s = loadFrom("points:\n  mode: elo\n  elo:\n    k-factor: 32");
        int even = s.eloDelta(100, 100);
        int killWeak = s.eloDelta(1000, 100);   // strong kills weak -> small reward
        int killStrong = s.eloDelta(100, 1000);  // weak kills strong -> big reward

        assertEquals(16, even, "even match with K=32 -> 16");
        assertTrue(killWeak < even, "killing a weaker player is worth less");
        assertTrue(killStrong > even, "killing a stronger player is worth more");
        assertTrue(killWeak >= 1, "a kill always grants at least 1 point");
    }
}
