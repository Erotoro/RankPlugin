package org.rankplugin.rankplugin.storage;

import org.bukkit.plugin.java.JavaPlugin;
import org.rankplugin.rankplugin.config.Settings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * All database access runs on a single dedicated thread, so the main server thread is never
 * blocked by I/O and operations are naturally serialized (no connection-pool races). A single
 * long-lived connection is validated and transparently re-opened — this keeps MySQL from dying
 * after its idle timeout, which the previous one-shot connection did not handle.
 */
public final class DatabaseManager {

    /** Result of an offline (DB-side) score change. */
    public static final class AdjustResult {
        public final boolean found;
        public final int newScore;

        AdjustResult(boolean found, int newScore) {
            this.found = found;
            this.newScore = newScore;
        }
    }

    public enum AdjustMode { SET, ADD, TAKE }

    @FunctionalInterface
    private interface SqlTask<T> {
        T run(Connection conn) throws SQLException;
    }

    /** Columns selected for a full {@link PlayerStats} row. */
    private static final String STAT_COLUMNS = "uuid, name, score, kills, deaths, max_streak";

    private final JavaPlugin plugin;
    private final Settings settings;
    private final ExecutorService io;

    private Dialect dialect;
    private String jdbcUrl;
    private String jdbcUser;
    private String jdbcPassword;
    private volatile Connection connection;

    public DatabaseManager(@NotNull JavaPlugin plugin, @NotNull Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "RankPlugin-DB");
            t.setDaemon(true);
            return t;
        };
        this.io = Executors.newSingleThreadExecutor(factory);
    }

    /** Open the connection and create/upgrade the schema. Runs synchronously during onEnable. */
    public void init() throws SQLException {
        if ("mysql".equalsIgnoreCase(settings.dbType)) {
            dialect = Dialect.MYSQL;
            jdbcUrl = "jdbc:mysql://" + settings.dbHost + ":" + settings.dbPort + "/" + settings.dbName
                    + "?autoReconnect=true&useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8";
            jdbcUser = settings.dbUser;
            jdbcPassword = settings.dbPassword;
            loadDriver("com.mysql.cj.jdbc.Driver");
        } else {
            dialect = Dialect.SQLITE;
            File dataFolder = plugin.getDataFolder();
            if (!dataFolder.exists() && !dataFolder.mkdirs()) {
                throw new SQLException("Could not create plugin data folder.");
            }
            File dbFile = new File(dataFolder, settings.dbFile);
            jdbcUrl = "jdbc:sqlite:" + dbFile.getPath();
            jdbcUser = null;
            jdbcPassword = null;
            loadDriver("org.sqlite.JDBC");
        }

        openConnection();
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS player_scores ("
                    + "uuid VARCHAR(36) NOT NULL PRIMARY KEY, "
                    + "name VARCHAR(16), "
                    + "score INTEGER NOT NULL DEFAULT 0, "
                    + "kills INTEGER NOT NULL DEFAULT 0, "
                    + "deaths INTEGER NOT NULL DEFAULT 0, "
                    + "max_streak INTEGER NOT NULL DEFAULT 0)");
        }
        migrateSchema();
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS rank_meta ("
                    + "mkey VARCHAR(64) NOT NULL PRIMARY KEY, mvalue VARCHAR(255))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS rank_season_archive ("
                    + "season INTEGER NOT NULL, uuid VARCHAR(36), name VARCHAR(16), "
                    + "score INTEGER NOT NULL DEFAULT 0, kills INTEGER NOT NULL DEFAULT 0, "
                    + "deaths INTEGER NOT NULL DEFAULT 0, max_streak INTEGER NOT NULL DEFAULT 0)");
        }
        plugin.getLogger().info("Connected to " + dialect + " database.");
    }

    /** Read a value from the key/value meta table, or {@code null} if the key is absent. */
    public CompletableFuture<String> loadMeta(@NotNull String key) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement("SELECT mvalue FROM rank_meta WHERE mkey = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString("mvalue") : null;
                }
            }
        });
    }

    /** Insert or update a meta key/value pair. */
    public CompletableFuture<Void> saveMeta(@NotNull String key, @NotNull String value) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(dialect.upsertMeta())) {
                ps.setString(1, key);
                ps.setString(2, value);
                ps.executeUpdate();
            }
            return null;
        });
    }

    /**
     * Archive the whole leaderboard under {@code season}, then reset scores to {@code initialPoints}
     * (and optionally clear kills/deaths/streaks). Runs as one transaction so a crash cannot leave a
     * half-reset table.
     */
    public CompletableFuture<Void> archiveAndReset(int season, boolean resetStats, int initialPoints) {
        return async(conn -> {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO rank_season_archive(season, uuid, name, score, kills, deaths, max_streak) "
                        + "SELECT ?, uuid, name, score, kills, deaths, max_streak FROM player_scores")) {
                    ps.setInt(1, season);
                    ps.executeUpdate();
                }
                String reset = resetStats
                        ? "UPDATE player_scores SET score = ?, kills = 0, deaths = 0, max_streak = 0"
                        : "UPDATE player_scores SET score = ?";
                try (PreparedStatement ps = conn.prepareStatement(reset)) {
                    ps.setInt(1, initialPoints);
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(previousAutoCommit);
            }
            return null;
        });
    }

    /** Add any columns missing from an older (score-only) install, preserving existing rows. */
    private void migrateSchema() throws SQLException {
        Set<String> columns = existingColumns();
        addColumnIfMissing(columns, "kills");
        addColumnIfMissing(columns, "deaths");
        addColumnIfMissing(columns, "max_streak");
    }

    private Set<String> existingColumns() throws SQLException {
        Set<String> columns = new HashSet<>();
        String sql = dialect == Dialect.MYSQL
                ? "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = 'player_scores'"
                : "PRAGMA table_info(player_scores)";
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                // MySQL exposes "column_name", SQLite's PRAGMA exposes "name".
                String col = dialect == Dialect.MYSQL ? rs.getString("column_name") : rs.getString("name");
                if (col != null) {
                    columns.add(col.toLowerCase());
                }
            }
        }
        return columns;
    }

    private void addColumnIfMissing(@NotNull Set<String> columns, @NotNull String column) throws SQLException {
        if (columns.contains(column)) {
            return;
        }
        try (Statement st = connection.createStatement()) {
            st.executeUpdate("ALTER TABLE player_scores ADD COLUMN " + column + " INTEGER NOT NULL DEFAULT 0");
        }
        plugin.getLogger().info("Upgraded database: added '" + column + "' column to player_scores.");
    }

    private void loadDriver(@NotNull String driverClass) {
        try {
            // The driver is shaded into this jar; force-load it so DriverManager can resolve the URL
            // even on servers whose classloader does not auto-run the service file.
            Class.forName(driverClass);
        } catch (ClassNotFoundException e) {
            plugin.getLogger().warning("JDBC driver " + driverClass + " not found on the classpath.");
        }
    }

    private void openConnection() throws SQLException {
        if (jdbcUser == null) {
            connection = DriverManager.getConnection(jdbcUrl);
        } else {
            connection = DriverManager.getConnection(jdbcUrl, jdbcUser, jdbcPassword);
        }
    }

    /** Return a live connection, transparently re-opening a stale/closed one. */
    private Connection conn() throws SQLException {
        if (connection == null || connection.isClosed() || !connection.isValid(2)) {
            openConnection();
        }
        return connection;
    }

    private <T> CompletableFuture<T> async(@NotNull SqlTask<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        io.execute(() -> {
            try {
                future.complete(task.run(conn()));
            } catch (Throwable t) {
                plugin.getLogger().log(Level.SEVERE, "Database operation failed", t);
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    /** Full stat row for the player, or {@code null} if they have no row yet. */
    public CompletableFuture<PlayerStats> load(@NotNull UUID uuid) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT " + STAT_COLUMNS + " FROM player_scores WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? readRow(rs) : null;
                }
            }
        });
    }

    /** Convenience score-only load, kept for callers that only care about points. */
    public CompletableFuture<Integer> loadScore(@NotNull UUID uuid) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT score FROM player_scores WHERE uuid = ?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt("score") : null;
                }
            }
        });
    }

    /** Persist a single full stat row. */
    public CompletableFuture<Void> save(@NotNull PlayerStats stats) {
        return async(conn -> {
            upsertFull(conn, stats);
            return null;
        });
    }

    /** Persist a whole batch in one transaction — used by auto-save and shutdown. */
    public CompletableFuture<Void> saveBatch(@NotNull Map<UUID, PlayerStats> batch) {
        return async(conn -> {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(dialect.upsertFull())) {
                for (PlayerStats stats : batch.values()) {
                    bindFull(ps, stats);
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(previousAutoCommit);
            }
            return null;
        });
    }

    /** Top players for the given leaderboard dimension. */
    public CompletableFuture<List<PlayerStats>> top(@NotNull StatBoard board, int limit) {
        return async(conn -> {
            List<PlayerStats> out = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT " + STAT_COLUMNS + " FROM player_scores ORDER BY " + board.orderBy() + " LIMIT ?")) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(readRow(rs));
                    }
                }
            }
            return out;
        });
    }

    /** Top players for the given board, skipping {@code offset} rows first — used for GUI paging. */
    public CompletableFuture<List<PlayerStats>> top(@NotNull StatBoard board, int limit, int offset) {
        return async(conn -> {
            List<PlayerStats> out = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT " + STAT_COLUMNS + " FROM player_scores ORDER BY " + board.orderBy()
                            + " LIMIT ? OFFSET ?")) {
                ps.setInt(1, limit);
                ps.setInt(2, Math.max(0, offset));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(readRow(rs));
                    }
                }
            }
            return out;
        });
    }

    /** The player's 1-based position on a board, or -1 if they have no row yet. */
    public CompletableFuture<Integer> positionOf(@NotNull StatBoard board, @NotNull UUID uuid) {
        return async(conn -> {
            String metric = board.metric();
            try (PreparedStatement mine = conn.prepareStatement(
                    "SELECT " + metric + " AS m FROM player_scores WHERE uuid = ?")) {
                mine.setString(1, uuid.toString());
                try (ResultSet rs = mine.executeQuery()) {
                    if (!rs.next()) {
                        return -1;
                    }
                    double value = rs.getDouble("m");
                    try (PreparedStatement count = conn.prepareStatement(
                            "SELECT COUNT(*) FROM player_scores WHERE " + metric + " > ?")) {
                        count.setDouble(1, value);
                        try (ResultSet cr = count.executeQuery()) {
                            return cr.next() ? cr.getInt(1) + 1 : 1;
                        }
                    }
                }
            }
        });
    }

    /** Look up a player's row by (case-insensitive) name. */
    public CompletableFuture<PlayerStats> findByName(@NotNull String name) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT " + STAT_COLUMNS + " FROM player_scores WHERE LOWER(name) = LOWER(?) LIMIT 1")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? readRow(rs) : null;
                }
            }
        });
    }

    /**
     * Apply a SET/ADD/TAKE to an offline player's score identified by name, clamped to config bounds.
     * Combat stats (kills/deaths/streak) are left untouched. Returns {@link AdjustResult#found}=false
     * when no such player exists in the database.
     */
    public CompletableFuture<AdjustResult> adjustOffline(@NotNull String name, @NotNull AdjustMode mode, int amount) {
        return async(conn -> {
            String uuid;
            String storedName;
            int current;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT uuid, name, score FROM player_scores WHERE LOWER(name) = LOWER(?) LIMIT 1")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return new AdjustResult(false, 0);
                    }
                    uuid = rs.getString("uuid");
                    storedName = rs.getString("name");
                    current = rs.getInt("score");
                }
            }
            int target;
            switch (mode) {
                case ADD: target = current + amount; break;
                case TAKE: target = current - amount; break;
                case SET:
                default: target = amount; break;
            }
            int clamped = settings.clamp(target);
            try (PreparedStatement ps = conn.prepareStatement(dialect.upsertScore())) {
                ps.setString(1, uuid);
                ps.setString(2, storedName);
                ps.setInt(3, clamped);
                ps.executeUpdate();
            }
            return new AdjustResult(true, clamped);
        });
    }

    private void upsertFull(@NotNull Connection conn, @NotNull PlayerStats stats) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(dialect.upsertFull())) {
            bindFull(ps, stats);
            ps.executeUpdate();
        }
    }

    private static void bindFull(@NotNull PreparedStatement ps, @NotNull PlayerStats stats) throws SQLException {
        UUID id = stats.uuid();
        ps.setString(1, id == null ? null : id.toString());
        ps.setString(2, stats.name());
        ps.setInt(3, stats.score());
        ps.setInt(4, stats.kills());
        ps.setInt(5, stats.deaths());
        ps.setInt(6, stats.maxStreak());
    }

    private static PlayerStats readRow(@NotNull ResultSet rs) throws SQLException {
        return new PlayerStats(
                parseUuid(rs.getString("uuid")),
                rs.getString("name"),
                rs.getInt("score"),
                rs.getInt("kills"),
                rs.getInt("deaths"),
                rs.getInt("max_streak"));
    }

    @Nullable
    private static UUID parseUuid(@Nullable String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Flush a final snapshot, then stop the worker and close the connection. Called from onDisable;
     * the batch was already submitted to the same single thread, so awaiting termination guarantees
     * it ran before we close.
     */
    public void shutdown(@NotNull Map<UUID, PlayerStats> finalStats) {
        if (!finalStats.isEmpty()) {
            saveBatch(finalStats);
        }
        io.shutdown();
        try {
            if (!io.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Database flush timed out; some scores may not be saved.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {
            // shutting down anyway
        }
    }
}
