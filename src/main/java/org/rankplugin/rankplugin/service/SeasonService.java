package org.rankplugin.rankplugin.service;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.rankplugin.rankplugin.config.Reward;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.PlayerStats;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Owns the current season number and performs season resets: archive the leaderboard, hand out
 * prizes to the top players, wipe scores back to the starting value and start a fresh season. The
 * number and the season start time are persisted in the {@code rank_meta} table so they survive
 * restarts. Optional auto-reset fires after a configured number of days.
 */
public final class SeasonService {

    private final JavaPlugin plugin;
    private final DatabaseManager db;
    private final ScoreService scores;
    private final Settings settings;
    private final LanguageManager lang;
    private final RewardService rewards;

    private final AtomicBoolean resetting = new AtomicBoolean(false);
    private volatile int number = 1;
    private volatile long startedEpoch = System.currentTimeMillis();
    private BukkitTask autoTask;

    public SeasonService(@NotNull JavaPlugin plugin, @NotNull DatabaseManager db, @NotNull ScoreService scores,
                         @NotNull Settings settings, @NotNull LanguageManager lang, @NotNull RewardService rewards) {
        this.plugin = plugin;
        this.db = db;
        this.scores = scores;
        this.settings = settings;
        this.lang = lang;
        this.rewards = rewards;
    }

    public int number() {
        return number;
    }

    public boolean isEnabled() {
        return settings.seasonEnabled;
    }

    /** Read the persisted season number and start time (blocking; only called during enable). */
    public void load() {
        number = parseIntOr(readMeta("season"), 1);
        String started = readMeta("season_started");
        if (started != null) {
            startedEpoch = parseLongOr(started, System.currentTimeMillis());
        } else {
            startedEpoch = System.currentTimeMillis();
            db.saveMeta("season_started", String.valueOf(startedEpoch));
        }
    }

    /** (Re)start the auto-reset watcher based on the current config. */
    public void startAutoReset() {
        stopAutoReset();
        if (!settings.seasonEnabled || settings.seasonAutoResetDays <= 0) {
            return;
        }
        long period = 20L * 60L * 30L; // check every 30 minutes
        autoTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            long due = settings.seasonAutoResetDays * 86_400_000L;
            if (!resetting.get() && System.currentTimeMillis() - startedEpoch >= due) {
                reset(plugin.getServer().getConsoleSender());
            }
        }, period, period);
    }

    public void stopAutoReset() {
        if (autoTask != null) {
            autoTask.cancel();
            autoTask = null;
        }
    }

    /**
     * Trigger a season reset. Returns {@code false} immediately when seasons are disabled or a reset
     * is already in progress; otherwise the work runs asynchronously and finishes on the main thread.
     */
    public boolean reset(@NotNull CommandSender initiator) {
        if (!settings.seasonEnabled || !resetting.compareAndSet(false, true)) {
            return false;
        }
        int rewardCount = settings.seasonRewardCount();
        scores.saveAllAsync()
                .thenCompose(v -> rewardCount > 0
                        ? db.top(StatBoard.SCORE, rewardCount)
                        : CompletableFuture.<List<PlayerStats>>completedFuture(Collections.emptyList()))
                .thenCompose(winners -> db.archiveAndReset(number, settings.seasonResetStats, settings.initialPoints)
                        .thenApply(ignored -> winners))
                .whenComplete((winners, error) -> scores.runSync(() -> finish(initiator, winners, error)));
        return true;
    }

    private void finish(@NotNull CommandSender initiator, List<PlayerStats> winners, Throwable error) {
        resetting.set(false);
        if (error != null) {
            plugin.getLogger().log(Level.SEVERE, "Season reset failed", error);
            lang.send(initiator, "db_error", "%error%", "season reset");
            return;
        }
        int endedSeason = number;
        awardWinners(winners, endedSeason);

        scores.applySeasonReset(settings.initialPoints, settings.seasonResetStats);

        number = endedSeason + 1;
        startedEpoch = System.currentTimeMillis();
        db.saveMeta("season", String.valueOf(number));
        db.saveMeta("season_started", String.valueOf(startedEpoch));

        if (!settings.seasonEndBroadcast.isEmpty()) {
            lang.broadcastRaw(settings.seasonEndBroadcast, "%season%", String.valueOf(endedSeason));
        }
        if (!settings.seasonStartBroadcast.isEmpty()) {
            lang.broadcastRaw(settings.seasonStartBroadcast, "%season%", String.valueOf(number));
        }
        lang.send(initiator, "season_reset_done", "%season%", String.valueOf(number));
        scores.refreshLeaderboardAsync();
    }

    private void awardWinners(List<PlayerStats> winners, int endedSeason) {
        if (winners == null) {
            return;
        }
        for (int i = 0; i < winners.size(); i++) {
            PlayerStats winner = winners.get(i);
            Reward prize = settings.seasonRewards.get(i + 1);
            if (prize == null || winner.uuid() == null) {
                continue;
            }
            String[] pairs = {"%position%", String.valueOf(i + 1), "%season%", String.valueOf(endedSeason)};
            Player online = plugin.getServer().getPlayer(winner.uuid());
            if (online != null) {
                rewards.give(online, prize, pairs);
            } else {
                String name = winner.name() != null ? winner.name() : "?";
                rewards.giveOffline(plugin.getServer().getOfflinePlayer(winner.uuid()), name, prize, pairs);
            }
        }
    }

    private String readMeta(@NotNull String key) {
        try {
            return db.loadMeta(key).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not read season meta '" + key + "'", e);
            return null;
        }
    }

    private static int parseIntOr(String value, int fallback) {
        try {
            return value != null ? Integer.parseInt(value) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLongOr(String value, long fallback) {
        try {
            return value != null ? Long.parseLong(value) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
