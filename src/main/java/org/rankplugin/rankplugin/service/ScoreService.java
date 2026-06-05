package org.rankplugin.rankplugin.service;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.ScoreEntry;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * Authoritative in-memory store for ONLINE players (the cache is the source of truth while a
 * player is connected) backed by asynchronous persistence. Database work happens off the main
 * thread; every callback is hopped back onto the main thread before touching the Bukkit API.
 */
public final class ScoreService {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final Settings settings;
    private final LanguageManager lang;

    private final Map<UUID, Integer> cache = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private volatile List<ScoreEntry> leaderboard = Collections.emptyList();

    public ScoreService(@NotNull JavaPlugin plugin, @NotNull DatabaseManager db,
                        @NotNull Settings settings, @NotNull LanguageManager lang) {
        this.plugin = plugin;
        this.db = db;
        this.settings = settings;
        this.lang = lang;
    }

    /** Load a joining player; {@code onLoaded} runs on the main thread with the resolved score. */
    public void loadAsync(@NotNull Player player, @NotNull IntConsumer onLoaded) {
        UUID id = player.getUniqueId();
        names.put(id, player.getName());
        db.loadScore(id).whenComplete((stored, error) -> runSync(() -> {
            if (error != null) {
                if (player.isOnline()) {
                    lang.send(player, "db_error", "%error%", "load");
                }
                cache.putIfAbsent(id, settings.initialPoints);
                return;
            }
            int value = (stored != null) ? stored : settings.initialPoints;
            cache.put(id, value);
            names.put(id, player.getName()); // re-assert after the async round-trip (guards instant relog)
            if (stored == null) {
                // First time seen — persist the starting balance so leaderboards include them.
                db.save(id, player.getName(), value).whenComplete((v, e) -> logIfError(e, "persist initial points"));
            }
            if (player.isOnline()) {
                onLoaded.accept(value);
            }
        }));
    }

    public boolean isLoaded(@NotNull UUID id) {
        return cache.containsKey(id);
    }

    public int get(@NotNull UUID id) {
        return cache.getOrDefault(id, settings.initialPoints);
    }

    /** Set an online player's score (clamped) and return the new value. */
    public int setOnline(@NotNull UUID id, int value) {
        int clamped = settings.clamp(value);
        cache.put(id, clamped);
        return clamped;
    }

    /** Add a delta to an online player's score (clamped) and return the new value. */
    public int addOnline(@NotNull UUID id, int delta) {
        return setOnline(id, get(id) + delta);
    }

    public void rememberName(@NotNull UUID id, @NotNull String name) {
        names.put(id, name);
    }

    public void saveAsync(@NotNull UUID id) {
        if (!cache.containsKey(id)) return;
        String name = names.getOrDefault(id, id.toString());
        db.save(id, name, cache.get(id)).whenComplete((v, e) -> logIfError(e, "save player"));
    }

    /** Save then drop a player from the cache (on quit). */
    public void unloadAsync(@NotNull UUID id) {
        if (!cache.containsKey(id)) return;
        String name = names.getOrDefault(id, id.toString());
        int score = cache.get(id);
        db.save(id, name, score).whenComplete((v, e) -> {
            logIfError(e, "save player on quit");
            cache.remove(id);
            names.remove(id);
        });
    }

    public void saveAllAsync() {
        if (cache.isEmpty()) return;
        db.saveBatch(new HashMap<>(cache), new HashMap<>(names))
                .whenComplete((v, e) -> logIfError(e, "auto-save"));
    }

    public void refreshLeaderboardAsync() {
        db.top(settings.leaderboardSize).whenComplete((list, e) -> {
            if (e == null && list != null) {
                leaderboard = list;
            } else {
                logIfError(e, "refresh leaderboard");
            }
        });
    }

    /** Cached leaderboard (refreshed on the save interval) — used by placeholders. */
    public List<ScoreEntry> cachedLeaderboard() {
        return leaderboard;
    }

    /** Fresh leaderboard query; {@code onMain} runs on the main thread with the result (or empty on error). */
    public void topAsync(int limit, @NotNull Consumer<List<ScoreEntry>> onMain) {
        db.top(limit).whenComplete((list, e) -> runSync(() -> {
            if (e != null || list == null) {
                logIfError(e, "query leaderboard");
                onMain.accept(Collections.emptyList());
            } else {
                onMain.accept(list);
            }
        }));
    }

    /** Snapshot used by onDisable for the final synchronous flush. */
    public Map<UUID, Integer> snapshotScores() {
        return new HashMap<>(cache);
    }

    public Map<UUID, String> snapshotNames() {
        return new HashMap<>(names);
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
