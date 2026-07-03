package org.rankplugin.rankplugin.command;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.RewardService;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * Shared score-management logic for admins, used by both {@code /rank set|add|take} and
 * {@code /ranksystem set|add|take}. Online players go through the live cache; offline players are
 * updated directly in the database by name.
 */
public final class AdminActions {

    private final ScoreService scores;
    private final Settings settings;
    private final LanguageManager lang;
    private final DatabaseManager db;
    private final RewardService rewards;

    public AdminActions(@NotNull ScoreService scores, @NotNull Settings settings,
                        @NotNull LanguageManager lang, @NotNull DatabaseManager db,
                        @NotNull RewardService rewards) {
        this.scores = scores;
        this.settings = settings;
        this.lang = lang;
        this.db = db;
        this.rewards = rewards;
    }

    /** Apply SET/ADD/TAKE to a player by name and report the result to {@code sender}. */
    public void adjust(@NotNull CommandSender sender, @NotNull DatabaseManager.AdjustMode mode,
                       @NotNull String targetName, int amount) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            UUID id = online.getUniqueId();
            int newScore;
            switch (mode) {
                case SET: newScore = scores.setOnline(id, amount); break;
                case ADD: newScore = scores.addOnline(id, amount); break;
                case TAKE:
                default: newScore = scores.addOnline(id, -amount); break;
            }
            scores.saveAsync(id);
            grantRankUps(online, newScore);
            feedback(sender, mode, online.getName(), newScore, amount);
            return;
        }

        db.adjustOffline(targetName, mode, amount).whenComplete((result, error) -> scores.runSync(() -> {
            if (error != null || result == null || !result.found) {
                lang.send(sender, "player_not_found");
            } else {
                feedback(sender, mode, targetName, result.newScore, amount);
            }
        }));
    }

    /** Reset a player (online or offline) to the configured initial value. */
    public void reset(@NotNull CommandSender sender, @NotNull String targetName) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            int value = scores.setOnline(online.getUniqueId(), settings.initialPoints);
            scores.saveAsync(online.getUniqueId());
            lang.send(sender, "reset_success",
                    "%player%", online.getName(), "%initial%", String.valueOf(value));
            lang.send(online, "reset_target", "%initial%", String.valueOf(value));
            return;
        }
        db.adjustOffline(targetName, DatabaseManager.AdjustMode.SET, settings.initialPoints)
                .whenComplete((result, error) -> scores.runSync(() -> {
                    if (error != null || result == null || !result.found) {
                        lang.send(sender, "player_not_found");
                    } else {
                        lang.send(sender, "reset_success",
                                "%player%", targetName, "%initial%", String.valueOf(result.newScore));
                    }
                }));
    }

    private void feedback(@NotNull CommandSender sender, @NotNull DatabaseManager.AdjustMode mode,
                          @NotNull String name, int newScore, int amount) {
        switch (mode) {
            case SET:
                lang.send(sender, "score_set", "%player%", name, "%score%", String.valueOf(newScore));
                break;
            case ADD:
                lang.send(sender, "score_add", "%player%", name,
                        "%amount%", String.valueOf(amount), "%score%", String.valueOf(newScore));
                break;
            case TAKE:
                lang.send(sender, "score_take", "%player%", name,
                        "%amount%", String.valueOf(amount), "%score%", String.valueOf(newScore));
                break;
        }
    }

    /** Grant rank-up rewards when an admin change pushes an online player into a higher rank. */
    private void grantRankUps(@NotNull Player online, int newScore) {
        if (!settings.rewardsEnabled) {
            return;
        }
        for (Rank rank : scores.claimRankUps(online.getUniqueId())) {
            rewards.give(online, rank.reward(),
                    "%rank%", rank.display(),
                    "%score%", String.valueOf(newScore));
        }
    }

    public static DatabaseManager.AdjustMode parseMode(@NotNull String sub) {
        switch (sub.toLowerCase()) {
            case "set": return DatabaseManager.AdjustMode.SET;
            case "add": return DatabaseManager.AdjustMode.ADD;
            case "take": return DatabaseManager.AdjustMode.TAKE;
            default: return null;
        }
    }
}
