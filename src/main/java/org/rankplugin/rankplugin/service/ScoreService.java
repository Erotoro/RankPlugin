package org.rankplugin.rankplugin.service;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.PlayerStats;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Authoritative in-memory store for ONLINE players (the cache is the source of truth while a
 * player is connected) backed by asynchronous persistence. Every mutating method is called from the
 * main thread; database work happens off it, and every callback is hopped back onto the main thread
 * before touching the Bukkit API.
 */
public final class ScoreService {

    /** Mutable live state for one online player. Only ever touched on the main thread. */
    private static final class PlayerData {
        String name;
        int score;
        int kills;
        int deaths;
        int currentStreak;
        int maxStreak;
        // Highest rank index already granted this session; guards against re-firing rank-up rewards.
        int highestRankIndex = -1;

        PlayerData(String name, int score, int kills, int deaths, int maxStreak) {
            this.name = name;
            this.score = score;
            this.kills = kills;
            this.deaths = deaths;
            this.maxStreak = maxStreak;
        }

        PlayerStats snapshot(UUID id) {
            return new PlayerStats(id, name, score, kills, deaths, maxStreak);
        }
    }

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final Settings settings;
    private final LanguageManager lang;

    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();
    private final Map<StatBoard, List<PlayerStats>> boards = new ConcurrentHashMap<>();

    public ScoreService(@NotNull JavaPlugin plugin, @NotNull DatabaseManager db,
                        @NotNull Settings settings, @NotNull LanguageManager lang) {
        this.plugin = plugin;
        this.db = db;
        this.settings = settings;
        this.lang = lang;
    }

    /** Callback for a finished player load: the resolved score and whether this is their first join. */
    @FunctionalInterface
    public interface LoadCallback {
        void onLoaded(int score, boolean firstJoin);
    }

    /** Load a joining player; {@code onLoaded} runs on the main thread with the score and first-join flag. */
    public void loadAsync(@NotNull Player player, @NotNull LoadCallback onLoaded) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        db.load(id).whenComplete((stored, error) -> runSync(() -> {
            if (error != null) {
                if (player.isOnline()) {
                    lang.send(player, "db_error", "%error%", "load");
                }
                cache.putIfAbsent(id, new PlayerData(name, settings.initialPoints, 0, 0, 0));
                return;
            }
            boolean firstJoin = stored == null;
            PlayerData data = firstJoin
                    ? new PlayerData(name, settings.initialPoints, 0, 0, 0)
                    : new PlayerData(name, stored.score(), stored.kills(), stored.deaths(), stored.maxStreak());
            data.name = name; // re-assert the live name after the async round-trip (guards instant relog)
            // Baseline the reward watermark to the current rank so joining never re-grants past rewards.
            data.highestRankIndex = settings.rankIndex(data.score);
            cache.put(id, data);
            if (firstJoin) {
                // First time seen — persist the starting row so leaderboards include them.
                db.save(data.snapshot(id)).whenComplete((v, e) -> logIfError(e, "persist initial stats"));
            }
            if (player.isOnline()) {
                onLoaded.onLoaded(data.score, firstJoin);
            }
        }));
    }

    public boolean isLoaded(@NotNull UUID id) {
        return cache.containsKey(id);
    }

    public int get(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        return data != null ? data.score : settings.initialPoints;
    }

    public int getKills(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        return data != null ? data.kills : 0;
    }

    public int getDeaths(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        return data != null ? data.deaths : 0;
    }

    public int getStreak(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        return data != null ? data.currentStreak : 0;
    }

    public int getMaxStreak(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        return data != null ? data.maxStreak : 0;
    }

    /**
     * Set an online player's score (clamped) and return the new value. Seeds a cache entry if one is
     * not present yet, so admin edits during the brief join window are never silently dropped.
     */
    public int setOnline(@NotNull UUID id, int value) {
        int clamped = settings.clamp(value);
        PlayerData data = cache.computeIfAbsent(id, k -> new PlayerData(null, clamped, 0, 0, 0));
        data.score = clamped;
        return clamped;
    }

    /** Add a delta to an online player's score (clamped) and return the new value. */
    public int addOnline(@NotNull UUID id, int delta) {
        return setOnline(id, get(id) + delta);
    }

    /** Record a kill for the killer (kills++). No-op if the player is not cached. */
    public void addKill(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data != null) {
            data.kills++;
        }
    }

    /** Record a death for the victim (deaths++). No-op if the player is not cached. */
    public void addDeath(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data != null) {
            data.deaths++;
        }
    }

    /** Advance the current kill streak, update the best streak, and return the new current value. */
    public int incrementStreak(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data == null) {
            return 0;
        }
        data.currentStreak++;
        if (data.currentStreak > data.maxStreak) {
            data.maxStreak = data.currentStreak;
        }
        return data.currentStreak;
    }

    /** Reset the current kill streak (e.g. on death). The best streak is preserved. */
    public void resetStreak(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data != null) {
            data.currentStreak = 0;
        }
    }

    /**
     * Return the ranks (ascending) a player has newly reached since the last check and advance the
     * reward watermark, so each rank pays out at most once per session. Empty when ranks are off, the
     * player is not cached, or no upward transition happened (dropping a rank never re-arms rewards).
     */
    @NotNull
    public List<Rank> claimRankUps(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data == null || !settings.ranksActive()) {
            return Collections.emptyList();
        }
        int newIndex = settings.rankIndex(data.score);
        if (newIndex <= data.highestRankIndex) {
            return Collections.emptyList();
        }
        int from = Math.max(0, data.highestRankIndex + 1);
        List<Rank> gained = new ArrayList<>(settings.ranks.subList(from, newIndex + 1));
        data.highestRankIndex = newIndex;
        return gained;
    }

    /**
     * Reset every online player's live state for a new season: score back to the initial value,
     * streak cleared, reward watermark re-baselined and (optionally) combat stats wiped. Called on the
     * main thread right after the database has been archived and reset.
     */
    public void applySeasonReset(int initialPoints, boolean resetStats) {
        int baseIndex = settings.rankIndex(initialPoints);
        for (PlayerData data : cache.values()) {
            data.score = initialPoints;
            data.currentStreak = 0;
            data.highestRankIndex = baseIndex;
            if (resetStats) {
                data.kills = 0;
                data.deaths = 0;
                data.maxStreak = 0;
            }
        }
    }

    public void rememberName(@NotNull UUID id, @NotNull String name) {
        PlayerData data = cache.get(id);
        if (data != null) {
            data.name = name;
        }
    }

    public void saveAsync(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data == null) {
            return;
        }
        db.save(data.snapshot(id)).whenComplete((v, e) -> logIfError(e, "save player"));
    }

    /** Save then drop a player from the cache (on quit). */
    public void unloadAsync(@NotNull UUID id) {
        PlayerData data = cache.get(id);
        if (data == null) {
            return;
        }
        db.save(data.snapshot(id)).whenComplete((v, e) -> {
            logIfError(e, "save player on quit");
            cache.remove(id);
        });
    }

    public CompletableFuture<Void> saveAllAsync() {
        if (cache.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> future = db.saveBatch(snapshotAll());
        future.whenComplete((v, e) -> logIfError(e, "auto-save"));
        return future;
    }

    /** Refresh every cached leaderboard (used by placeholders) on the save interval. */
    public void refreshLeaderboardAsync() {
        for (StatBoard board : StatBoard.values()) {
            db.top(board, settings.leaderboardSize).whenComplete((list, e) -> {
                if (e == null && list != null) {
                    boards.put(board, list);
                } else {
                    logIfError(e, "refresh leaderboard " + board);
                }
            });
        }
    }

    /** Cached leaderboard for a board (refreshed on the save interval) — used by placeholders. */
    @NotNull
    public List<PlayerStats> cachedBoard(@NotNull StatBoard board) {
        return boards.getOrDefault(board, Collections.emptyList());
    }

    /** Fresh leaderboard query; {@code onMain} runs on the main thread with the result (or empty). */
    public void topAsync(@NotNull StatBoard board, int limit, @NotNull Consumer<List<PlayerStats>> onMain) {
        db.top(board, limit).whenComplete((list, e) -> runSync(() -> {
            if (e != null || list == null) {
                logIfError(e, "query leaderboard");
                onMain.accept(Collections.emptyList());
            } else {
                onMain.accept(list);
            }
        }));
    }

    /** Snapshot used by auto-save and by onDisable for the final synchronous flush. */
    public Map<UUID, PlayerStats> snapshotAll() {
        Map<UUID, PlayerStats> out = new HashMap<>();
        for (Map.Entry<UUID, PlayerData> e : cache.entrySet()) {
            out.put(e.getKey(), e.getValue().snapshot(e.getKey()));
        }
        return out;
    }

    public void runSync(@NotNull Runnable r) {
        if (!plugin.isEnabled()) {
            r.run();
            return;
        }
        plugin.getServer().getScheduler().runTask(plugin, r);
    }

    private void logIfError(Throwable e, String what) {
        if (e != null) {
            plugin.getLogger().log(Level.SEVERE, "Failed to " + what, e);
        }
    }
}
