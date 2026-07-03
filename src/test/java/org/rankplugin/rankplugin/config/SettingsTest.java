package org.rankplugin.rankplugin.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        assertTrue(s.joinMessageEnabled, "join messages are on by default");
    }

    @Test
    void joinMessageCanBeDisabled() {
        assertTrue(loadFrom("").joinMessageEnabled);
        assertFalse(loadFrom("join-message: false").joinMessageEnabled);
    }

    /** The config.yml shipped in the jar must be valid YAML and parse cleanly with sane defaults. */
    @Test
    void bundledConfigIsValid() {
        InputStream in = SettingsTest.class.getResourceAsStream("/config.yml");
        assertNotNull(in, "config.yml is missing from resources");
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(
                new InputStreamReader(in, StandardCharsets.UTF_8));
        Settings s = new Settings();
        s.load(cfg); // must not throw

        assertEquals("en", s.language);
        assertTrue(s.joinMessageEnabled);
        assertEquals(100, s.initialPoints);
        assertFalse(s.ranksEnabled, "ranks ship disabled");
        assertFalse(s.rewardsEnabled, "rewards ship disabled");
        assertFalse(s.seasonEnabled, "seasons ship disabled");
        assertFalse(s.guiEnabled, "gui ships disabled");
        assertEquals(5, s.ranks.size(), "the five example tiers are parsed");
        assertNotNull(s.rankFor(1500).reward(), "the Gold example tier carries a reward block");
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
    void ranksAreDisabledByDefault() {
        Settings s = loadFrom("");
        assertFalse(s.ranksActive(), "ranks are an opt-in layer");
        assertTrue(s.ranks.isEmpty());
        // Every rank query is safe (returns null/empty) when the layer is off.
        assertEquals(null, s.rankFor(9999));
        assertEquals(null, s.nextRank(9999));
    }

    @Test
    void ranksResolveTiersAndSortByMinScore() {
        Settings s = loadFrom(String.join("\n",
                "ranks:",
                "  enabled: true",
                "  tiers:",
                "    gold:",
                "      min-score: 1000",
                "      display: '<gold>Gold</gold>'",
                "    bronze:",              // deliberately out of order in the file
                "      min-score: 0",
                "      display: '<gray>Bronze</gray>'",
                "    diamond:",
                "      min-score: 3000",
                "      display: '<aqua>Diamond</aqua>'"));

        assertTrue(s.ranksActive());
        assertEquals(3, s.ranks.size());
        assertEquals("bronze", s.ranks.get(0).id(), "tiers are sorted ascending by min-score");
        assertEquals("diamond", s.ranks.get(2).id());

        assertEquals("bronze", s.rankFor(0).id());
        assertEquals("bronze", s.rankFor(999).id(), "holds the highest tier reached");
        assertEquals("gold", s.rankFor(1000).id());
        assertEquals("diamond", s.rankFor(5000).id());

        assertEquals("gold", s.nextRank(500).id());
        assertEquals(null, s.nextRank(5000), "no next rank at the top");
    }

    @Test
    void progressScalesBetweenAdjacentTiers() {
        Settings s = loadFrom(String.join("\n",
                "ranks:",
                "  enabled: true",
                "  tiers:",
                "    a:",
                "      min-score: 0",
                "    b:",
                "      min-score: 100",
                "    c:",
                "      min-score: 200"));

        assertEquals(0, s.progressPercent(0));
        assertEquals(50, s.progressPercent(50));
        assertEquals(50, s.progressPercent(150), "half way from b to c");
        assertEquals(100, s.progressPercent(999), "top rank reads as full");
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
