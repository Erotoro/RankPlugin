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
import java.util.List;
import java.util.Map;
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

    /** Open the connection and create the schema. Runs synchronously during onEnable. */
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
                    + "score INTEGER NOT NULL DEFAULT 0)");
        }
        plugin.getLogger().info("Connected to " + dialect + " database.");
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

    /** Score for the player, or {@code null} if they have no row yet. */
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

    public CompletableFuture<Void> save(@NotNull UUID uuid, @NotNull String name, int score) {
        return async(conn -> {
            upsert(conn, uuid, name, score);
            return null;
        });
    }

    /** Persist a whole batch in one transaction — used by auto-save and shutdown. */
    public CompletableFuture<Void> saveBatch(@NotNull Map<UUID, Integer> scores, @NotNull Map<UUID, String> names) {
        return async(conn -> {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(dialect.upsert())) {
                for (Map.Entry<UUID, Integer> e : scores.entrySet()) {
                    ps.setString(1, e.getKey().toString());
                    ps.setString(2, names.getOrDefault(e.getKey(), e.getKey().toString()));
                    ps.setInt(3, e.getValue());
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

    public CompletableFuture<List<ScoreEntry>> top(int limit) {
        return async(conn -> {
            List<ScoreEntry> out = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT uuid, name, score FROM player_scores ORDER BY score DESC LIMIT ?")) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new ScoreEntry(parseUuid(rs.getString("uuid")),
                                rs.getString("name"), rs.getInt("score")));
                    }
                }
            }
            return out;
        });
    }

    /** Look up a player's row by (case-insensitive) name. */
    public CompletableFuture<ScoreEntry> findByName(@NotNull String name) {
        return async(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT uuid, name, score FROM player_scores WHERE LOWER(name) = LOWER(?) LIMIT 1")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new ScoreEntry(parseUuid(rs.getString("uuid")),
                                rs.getString("name"), rs.getInt("score"));
                    }
                    return null;
                }
            }
        });
    }

    /**
     * Apply a SET/ADD/TAKE to an offline player identified by name, clamped to config bounds.
     * Returns {@link AdjustResult#found}=false when no such player exists in the database.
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
            upsert(conn, UUID.fromString(uuid), storedName, clamped);
            return new AdjustResult(true, clamped);
        });
    }

    private void upsert(@NotNull Connection conn, @NotNull UUID uuid, @NotNull String name, int score) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(dialect.upsert())) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setInt(3, score);
            ps.executeUpdate();
        }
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
    public void shutdown(@NotNull Map<UUID, Integer> finalScores, @NotNull Map<UUID, String> names) {
        if (!finalScores.isEmpty()) {
            saveBatch(finalScores, names);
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
