package org.rankplugin.rankplugin.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.ScoreEntry;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * {@code /rank} family:
 * <ul>
 *   <li>{@code /rank} — your own points</li>
 *   <li>{@code /rank top} — leaderboard</li>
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

    public RankCommand(@NotNull ScoreService scores, @NotNull Settings settings, @NotNull LanguageManager lang,
                       @NotNull DatabaseManager db, @NotNull AdminActions actions) {
        this.scores = scores;
        this.settings = settings;
        this.lang = lang;
        this.db = db;
        this.actions = actions;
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
            lang.send(p, "rank", "%score%", String.valueOf(scores.get(p.getUniqueId())));
            return true;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("top")) {
            showTop(sender);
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
            lang.send(sender, "rank_other",
                    "%player%", online.getName(),
                    "%score%", String.valueOf(scores.get(online.getUniqueId())));
            return true;
        }
        db.findByName(targetName).whenComplete((entry, error) -> scores.runSync(() -> {
            if (error != null || entry == null) {
                lang.send(sender, "player_not_found");
            } else {
                lang.send(sender, "rank_other",
                        "%player%", entry.name(),
                        "%score%", String.valueOf(entry.score()));
            }
        }));
        return true;
    }

    private void showTop(@NotNull CommandSender sender) {
        scores.topAsync(settings.leaderboardSize, list -> {
            if (list.isEmpty()) {
                lang.send(sender, "top_empty");
                return;
            }
            lang.send(sender, "top_header");
            int pos = 1;
            for (ScoreEntry entry : list) {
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
            if (sender.hasPermission("rankplugin.admin")) {
                options.addAll(ADMIN_SUBS);
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                options.add(p.getName());
            }
            return TabUtil.filter(options, args[0]);
        }
        if (args.length == 2 && (ADMIN_SUBS.contains(args[0].toLowerCase()))
                && sender.hasPermission("rankplugin.admin")) {
            return TabUtil.players(args[1]);
        }
        return Collections.emptyList();
    }
}
