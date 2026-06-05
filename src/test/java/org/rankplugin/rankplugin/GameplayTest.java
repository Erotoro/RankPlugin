package org.rankplugin.rankplugin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.listener.PlayerListener;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;

import java.io.File;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * End-to-end gameplay test: fires real {@link PlayerDeathEvent}s through {@link PlayerListener}
 * against a real SQLite database and asserts the actual point changes — fixed scoring, Elo,
 * anti-farm, killstreaks, the zero floor, and persistence.
 */
class GameplayTest {

    @TempDir
    Path tempDir;

    private JavaPlugin plugin;
    private LanguageManager lang;       // mocked: messaging is irrelevant to scoring
    private DatabaseManager db;

    @BeforeEach
    void setUp() {
        plugin = mock(JavaPlugin.class);
        lenient().when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        lenient().when(plugin.getLogger()).thenReturn(Logger.getLogger("RankPluginTest"));
        lenient().when(plugin.isEnabled()).thenReturn(true);
        lang = mock(LanguageManager.class);
    }

    @AfterEach
    void tearDown() {
        if (db != null) {
            db.shutdown(Collections.emptyMap(), Collections.emptyMap());
        }
    }

    private ScoreService service(String yaml) throws Exception {
        Settings settings = new Settings();
        settings.load(YamlConfiguration.loadConfiguration(new StringReader(yaml)));
        db = new DatabaseManager(plugin, settings);
        db.init();
        return new ScoreService(plugin, db, settings, lang);
    }

    private PlayerListener listener(ScoreService scores, String yaml) {
        Settings settings = new Settings();
        settings.load(YamlConfiguration.loadConfiguration(new StringReader(yaml)));
        return new PlayerListener(scores, settings, lang);
    }

    private Player player(String name) {
        Player p = mock(Player.class);
        lenient().when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        lenient().when(p.getName()).thenReturn(name);
        lenient().when(p.isOnline()).thenReturn(true);
        return p;
    }

    private void fireKill(PlayerListener listener, Player killer, Player victim) {
        PlayerDeathEvent event = mock(PlayerDeathEvent.class);
        when(event.getEntity()).thenReturn(victim);
        when(victim.getKiller()).thenReturn(killer);
        listener.onDeath(event);
    }

    @Test
    void fixedKillAwardsKillerAndSubtractsVictim() throws Exception {
        String yaml = "points:\n  mode: fixed\n  add: 5\n  subtract: 5\nanti-farm:\n  enabled: false\nkillstreak:\n  enabled: false";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player victim = player("Victim");
        scores.setOnline(killer.getUniqueId(), 100);
        scores.setOnline(victim.getUniqueId(), 100);

        fireKill(listener, killer, victim);

        assertEquals(105, scores.get(killer.getUniqueId()), "killer gains +5");
        assertEquals(95, scores.get(victim.getUniqueId()), "victim loses 5");
    }

    @Test
    void eloKillScalesWithRatingGap() throws Exception {
        String yaml = "points:\n  mode: elo\n  elo:\n    k-factor: 32\nanti-farm:\n  enabled: false\nkillstreak:\n  enabled: false";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player victim = player("Victim");
        scores.setOnline(killer.getUniqueId(), 100);
        scores.setOnline(victim.getUniqueId(), 100);

        fireKill(listener, killer, victim);

        // Even match, K=32 -> swing of 16.
        assertEquals(116, scores.get(killer.getUniqueId()));
        assertEquals(84, scores.get(victim.getUniqueId()));
    }

    @Test
    void antiFarmBlocksRepeatKillOfSameVictim() throws Exception {
        String yaml = "points:\n  add: 5\n  subtract: 5\nanti-farm:\n  enabled: true\n  cooldown-seconds: 60\nkillstreak:\n  enabled: false";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player victim = player("Victim");
        scores.setOnline(killer.getUniqueId(), 100);
        scores.setOnline(victim.getUniqueId(), 100);

        fireKill(listener, killer, victim);   // counts: +5
        fireKill(listener, killer, victim);   // within cooldown: blocked

        assertEquals(105, scores.get(killer.getUniqueId()), "second kill of same victim grants nothing");
        assertEquals(95, scores.get(victim.getUniqueId()), "victim not penalised twice");
    }

    @Test
    void killstreakAwardsBonusAtThreshold() throws Exception {
        String yaml = "points:\n  add: 5\n  subtract: 5\nanti-farm:\n  enabled: false\nkillstreak:\n  enabled: true\n  broadcast: false\n  rewards:\n    2: 50";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player v1 = player("Victim1");
        Player v2 = player("Victim2");
        scores.setOnline(killer.getUniqueId(), 100);
        scores.setOnline(v1.getUniqueId(), 100);
        scores.setOnline(v2.getUniqueId(), 100);

        fireKill(listener, killer, v1);   // +5 -> 105, streak 1
        fireKill(listener, killer, v2);   // +5 -> 110, streak 2 -> +50 bonus

        assertEquals(160, scores.get(killer.getUniqueId()), "two kills (+10) plus the streak-2 bonus (+50)");
    }

    @Test
    void victimScoreIsFlooredAtZero() throws Exception {
        String yaml = "points:\n  add: 5\n  subtract: 5\n  allow-negative: false\nanti-farm:\n  enabled: false\nkillstreak:\n  enabled: false";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player victim = player("Victim");
        scores.setOnline(killer.getUniqueId(), 0);
        scores.setOnline(victim.getUniqueId(), 3);   // only 3 points, loses 5

        fireKill(listener, killer, victim);

        assertEquals(0, scores.get(victim.getUniqueId()), "score never drops below zero");
    }

    @Test
    void killIsPersistedToDatabase() throws Exception {
        String yaml = "points:\n  add: 5\n  subtract: 5\nanti-farm:\n  enabled: false\nkillstreak:\n  enabled: false";
        ScoreService scores = service(yaml);
        PlayerListener listener = listener(scores, yaml);

        Player killer = player("Killer");
        Player victim = player("Victim");
        scores.setOnline(killer.getUniqueId(), 100);
        scores.setOnline(victim.getUniqueId(), 100);

        fireKill(listener, killer, victim);

        // The DB worker is single-threaded FIFO, so this read runs after the listener's saveAsync.
        int persistedKiller = db.loadScore(killer.getUniqueId()).get(5, TimeUnit.SECONDS);
        int persistedVictim = db.loadScore(victim.getUniqueId()).get(5, TimeUnit.SECONDS);
        assertEquals(105, persistedKiller, "killer's new score is written to SQLite");
        assertEquals(95, persistedVictim, "victim's new score is written to SQLite");
    }
}
