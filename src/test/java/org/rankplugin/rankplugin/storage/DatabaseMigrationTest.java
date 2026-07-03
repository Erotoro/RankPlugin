package org.rankplugin.rankplugin.storage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rankplugin.rankplugin.config.Settings;

import java.io.File;
import java.io.StringReader;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/** Verifies the score-only → full-stats schema upgrade preserves data, and that boards sort right. */
class DatabaseMigrationTest {

    @TempDir
    Path tempDir;

    private JavaPlugin plugin;
    private DatabaseManager db;

    @BeforeEach
    void setUp() {
        plugin = mock(JavaPlugin.class);
        lenient().when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        lenient().when(plugin.getLogger()).thenReturn(Logger.getLogger("RankPluginTest"));
        lenient().when(plugin.isEnabled()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        if (db != null) {
            db.shutdown(Collections.emptyMap());
        }
    }

    private Settings settings() {
        Settings s = new Settings();
        s.load(YamlConfiguration.loadConfiguration(new StringReader("")));
        return s;
    }

    @Test
    void upgradesLegacyScoreOnlyTableAndPreservesScores() throws Exception {
        UUID id = UUID.randomUUID();
        File dbFile = new File(tempDir.toFile(), "data.db");

        // Simulate an old install: a table with only uuid/name/score and one row.
        Class.forName("org.sqlite.JDBC");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getPath());
             Statement st = c.createStatement()) {
            st.executeUpdate("CREATE TABLE player_scores ("
                    + "uuid VARCHAR(36) NOT NULL PRIMARY KEY, name VARCHAR(16), "
                    + "score INTEGER NOT NULL DEFAULT 0)");
            st.executeUpdate("INSERT INTO player_scores(uuid, name, score) VALUES('"
                    + id + "', 'Veteran', 4242)");
        }

        db = new DatabaseManager(plugin, settings());
        db.init(); // must ALTER TABLE to add kills/deaths/max_streak without losing the row

        PlayerStats stats = db.load(id).get(5, TimeUnit.SECONDS);
        assertNotNull(stats, "existing row survives the upgrade");
        assertEquals(4242, stats.score(), "legacy score is preserved");
        assertEquals(0, stats.kills(), "new columns default to zero");
        assertEquals(0, stats.deaths());
        assertEquals(0, stats.maxStreak());
    }

    @Test
    void topOrdersByRequestedBoard() throws Exception {
        db = new DatabaseManager(plugin, settings());
        db.init();

        db.save(new PlayerStats(UUID.randomUUID(), "Alpha", 100, 30, 10, 5)).get(5, TimeUnit.SECONDS);
        db.save(new PlayerStats(UUID.randomUUID(), "Bravo", 500, 5, 1, 12)).get(5, TimeUnit.SECONDS);
        db.save(new PlayerStats(UUID.randomUUID(), "Carol", 300, 3, 30, 2)).get(5, TimeUnit.SECONDS);

        List<PlayerStats> byScore = db.top(StatBoard.SCORE, 10).get(5, TimeUnit.SECONDS);
        assertEquals("Bravo", byScore.get(0).name(), "highest score first");

        List<PlayerStats> byKills = db.top(StatBoard.KILLS, 10).get(5, TimeUnit.SECONDS);
        assertEquals("Alpha", byKills.get(0).name(), "most kills first");

        List<PlayerStats> byStreak = db.top(StatBoard.STREAK, 10).get(5, TimeUnit.SECONDS);
        assertEquals("Bravo", byStreak.get(0).name(), "best streak first");

        List<PlayerStats> byKdr = db.top(StatBoard.KDR, 10).get(5, TimeUnit.SECONDS);
        assertEquals("Bravo", byKdr.get(0).name(), "best K/D ratio first (5/1 = 5.0)");
    }

    @Test
    void positionAndPagingWork() throws Exception {
        db = new DatabaseManager(plugin, settings());
        db.init();

        UUID alpha = UUID.randomUUID();
        UUID bravo = UUID.randomUUID();
        UUID carol = UUID.randomUUID();
        db.save(new PlayerStats(alpha, "Alpha", 100, 1, 1, 1)).get(5, TimeUnit.SECONDS);
        db.save(new PlayerStats(bravo, "Bravo", 500, 1, 1, 1)).get(5, TimeUnit.SECONDS);
        db.save(new PlayerStats(carol, "Carol", 300, 1, 1, 1)).get(5, TimeUnit.SECONDS);

        assertEquals(1, db.positionOf(StatBoard.SCORE, bravo).get(5, TimeUnit.SECONDS), "highest score is #1");
        assertEquals(3, db.positionOf(StatBoard.SCORE, alpha).get(5, TimeUnit.SECONDS), "lowest score is #3");
        assertEquals(-1, db.positionOf(StatBoard.SCORE, UUID.randomUUID()).get(5, TimeUnit.SECONDS),
                "unknown player has no position");

        List<PlayerStats> page0 = db.top(StatBoard.SCORE, 2, 0).get(5, TimeUnit.SECONDS);
        List<PlayerStats> page1 = db.top(StatBoard.SCORE, 2, 2).get(5, TimeUnit.SECONDS);
        assertEquals("Bravo", page0.get(0).name(), "page 0 starts at the top");
        assertEquals(2, page0.size());
        assertEquals(1, page1.size(), "page 1 holds the remainder");
        assertEquals("Alpha", page1.get(0).name());
    }

    @Test
    void metaRoundTrips() throws Exception {
        db = new DatabaseManager(plugin, settings());
        db.init();

        assertEquals(null, db.loadMeta("season").get(5, TimeUnit.SECONDS), "missing key reads null");
        db.saveMeta("season", "3").get(5, TimeUnit.SECONDS);
        assertEquals("3", db.loadMeta("season").get(5, TimeUnit.SECONDS));
        db.saveMeta("season", "4").get(5, TimeUnit.SECONDS); // upsert overwrites
        assertEquals("4", db.loadMeta("season").get(5, TimeUnit.SECONDS));
    }

    @Test
    void archiveAndResetPreservesHistoryAndWipesScores() throws Exception {
        db = new DatabaseManager(plugin, settings());
        db.init();

        UUID alpha = UUID.randomUUID();
        db.save(new PlayerStats(alpha, "Alpha", 1200, 40, 8, 10)).get(5, TimeUnit.SECONDS);
        db.save(new PlayerStats(UUID.randomUUID(), "Bravo", 300, 12, 20, 4)).get(5, TimeUnit.SECONDS);

        // Reset season 1: scores go back to 100, combat stats kept (resetStats = false).
        db.archiveAndReset(1, false, 100).get(5, TimeUnit.SECONDS);

        PlayerStats afterReset = db.load(alpha).get(5, TimeUnit.SECONDS);
        assertEquals(100, afterReset.score(), "score reset to the initial value");
        assertEquals(40, afterReset.kills(), "combat stats preserved when resetStats is false");

        // The pre-reset standings are still readable from the archive.
        List<PlayerStats> topAfter = db.top(StatBoard.SCORE, 10).get(5, TimeUnit.SECONDS);
        assertEquals(2, topAfter.size(), "players remain, just with reset scores");
        assertEquals(100, topAfter.get(0).score());
    }
}
