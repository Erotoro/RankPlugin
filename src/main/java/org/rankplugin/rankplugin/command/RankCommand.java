package org.rankplugin.rankplugin.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.gui.LeaderboardGui;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.PlayerStats;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * {@code /rank} family:
 * <ul>
 *   <li>{@code /rank} — your own points (and rank, when the ranks layer is enabled)</li>
 *   <li>{@code /rank top} — leaderboard</li>
 *   <li>{@code /rank stats [player]} — kills / deaths / KDR / streaks</li>
 *   <li>{@code /rank <player>} — another player's points ({@code rankplugin.others})</li>
 *   <li>{@code /rank set|add|take <player> <amount>}, {@code /rank reset <player>} — admin</li>
 * </ul>
 */
public final class RankCommand implements CommandExecutor, TabCompleter {

    private static final List<String> ADMIN_SUBS = Arrays.asList("set", "add", "take", "reset");

    private final ScoreService scores;
    private final Settings settings;
    private final LanguageManager lang;
    private final DatabaseManager db;
    private final AdminActions actions;
    private final LeaderboardGui gui;

    public RankCommand(@NotNull ScoreService scores, @NotNull Settings settings, @NotNull LanguageManager lang,
                       @NotNull DatabaseManager db, @NotNull AdminActions actions, @NotNull LeaderboardGui gui) {
        this.scores = scores;
        this.settings = settings;
        this.lang = lang;
        this.db = db;
        this.actions = actions;
        this.gui = gui;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                lang.send(sender, "players_only");
                return true;
            }
            Player p = (Player) sender;
            String key = settings.ranksActive() ? "rank_ranked" : "rank";
            lang.send(p, key, rankedPairs(p.getName(), scores.get(p.getUniqueId())));
            return true;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("top")) {
            showTop(sender);
            return true;
        }

        if (sub.equals("stats")) {
            showStats(sender, args);
            return true;
        }

        if (sub.equals("reset")) {
            if (!sender.hasPermission("rankplugin.admin")) {
                lang.send(sender, "no_permission");
                return true;
            }
            if (args.length < 2) {
                lang.send(sender, "reset_usage");
                return true;
            }
            actions.reset(sender, args[1]);
            return true;
        }

        DatabaseManager.AdjustMode mode = AdminActions.parseMode(sub);
        if (mode != null) {
            if (!sender.hasPermission("rankplugin.admin")) {
                lang.send(sender, "no_permission");
                return true;
            }
            if (args.length < 3) {
                lang.send(sender, "usage_rank_admin");
                return true;
            }
            int amount;
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                lang.send(sender, "invalid_number", "%input%", args[2]);
                return true;
            }
            actions.adjust(sender, mode, args[1], amount);
            return true;
        }

        // /rank <player> — view someone else.
        if (!sender.hasPermission("rankplugin.others") && !sender.hasPermission("rankplugin.admin")) {
            lang.send(sender, "no_permission");
            return true;
        }
        String targetName = args[0];
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            String key = settings.ranksActive() ? "rank_other_ranked" : "rank_other";
            lang.send(sender, key, rankedPairs(online.getName(), scores.get(online.getUniqueId())));
            return true;
        }
        db.findByName(targetName).whenComplete((entry, error) -> scores.runSync(() -> {
            if (error != null || entry == null) {
                lang.send(sender, "player_not_found");
            } else {
                String key = settings.ranksActive() ? "rank_other_ranked" : "rank_other";
                lang.send(sender, key, rankedPairs(entry.name(), entry.score()));
            }
        }));
        return true;
    }

    /** Placeholder pairs for the (optionally ranked) rank messages. Extra pairs are harmless when unused. */
    private String[] rankedPairs(@NotNull String player, int score) {
        Rank current = settings.rankFor(score);
        Rank next = settings.nextRank(score);
        return new String[]{
                "%player%", player,
                "%score%", String.valueOf(score),
                "%rank%", current != null ? current.display() : "",
                "%rank_color%", current != null ? current.color() : "",
                "%next_rank%", next != null ? next.display() : settings.maxRankText,
                "%progress%", String.valueOf(settings.progressPercent(score)),
                "%progress_bar%", settings.progressBar(score)
        };
    }

    private void showStats(@NotNull CommandSender sender, @NotNull String[] args) {
        if (args.length < 2) {
            if (!(sender instanceof Player)) {
                lang.send(sender, "players_only");
                return;
            }
            UUID id = ((Player) sender).getUniqueId();
            sendStats(sender, "stats_self", sender.getName(),
                    scores.getKills(id), scores.getDeaths(id), scores.getStreak(id), scores.getMaxStreak(id));
            return;
        }

        if (!sender.hasPermission("rankplugin.others") && !sender.hasPermission("rankplugin.admin")) {
            lang.send(sender, "no_permission");
            return;
        }
        String targetName = args[1];
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            UUID id = online.getUniqueId();
            sendStats(sender, "stats_other", online.getName(),
                    scores.getKills(id), scores.getDeaths(id), scores.getStreak(id), scores.getMaxStreak(id));
            return;
        }
        db.findByName(targetName).whenComplete((entry, error) -> scores.runSync(() -> {
            if (error != null || entry == null) {
                lang.send(sender, "player_not_found");
            } else {
                // Current streak is a live value; an offline player is not on one.
                sendStats(sender, "stats_other", entry.name(),
                        entry.kills(), entry.deaths(), 0, entry.maxStreak());
            }
        }));
    }

    private void sendStats(@NotNull CommandSender sender, @NotNull String key, String player,
                           int kills, int deaths, int streak, int maxStreak) {
        lang.send(sender, key,
                "%player%", player == null ? "?" : player,
                "%kills%", String.valueOf(kills),
                "%deaths%", String.valueOf(deaths),
                "%kdr%", PlayerStats.formatKdr(kills, deaths),
                "%streak%", String.valueOf(streak),
                "%max_streak%", String.valueOf(maxStreak));
    }

    private void showTop(@NotNull CommandSender sender) {
        // Players get the interactive GUI when it is enabled; console always gets the text list.
        if (gui.isEnabled() && sender instanceof Player) {
            gui.open((Player) sender, StatBoard.SCORE, 0);
            return;
        }
        scores.topAsync(StatBoard.SCORE, settings.leaderboardSize, list -> {
            if (list.isEmpty()) {
                lang.send(sender, "top_empty");
                return;
            }
            lang.send(sender, "top_header");
            int pos = 1;
            for (PlayerStats entry : list) {
                lang.send(sender, "top_entry",
                        "%position%", String.valueOf(pos++),
                        "%player%", entry.name() == null ? "?" : entry.name(),
                        "%score%", String.valueOf(entry.score()));
            }
        });
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("top");
            options.add("stats");
            if (sender.hasPermission("rankplugin.admin")) {
                options.addAll(ADMIN_SUBS);
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                options.add(p.getName());
            }
            return TabUtil.filter(options, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("stats")) {
            return TabUtil.players(args[1]);
        }
        if (args.length == 2 && ADMIN_SUBS.contains(args[0].toLowerCase())
                && sender.hasPermission("rankplugin.admin")) {
            return TabUtil.players(args[1]);
        }
        return Collections.emptyList();
    }
}
