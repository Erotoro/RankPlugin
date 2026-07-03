package org.rankplugin.rankplugin.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.SeasonService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** {@code /ranksystem <reload|set|add|take|season> ...} — admin management, works offline. */
public final class RankSystemCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = Arrays.asList("reload", "set", "add", "take", "season");

    private final LanguageManager lang;
    private final AdminActions actions;
    private final SeasonService seasons;
    private final Runnable onReload;

    public RankSystemCommand(@NotNull LanguageManager lang, @NotNull AdminActions actions,
                             @NotNull SeasonService seasons, @NotNull Runnable onReload) {
        this.lang = lang;
        this.actions = actions;
        this.seasons = seasons;
        this.onReload = onReload;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            lang.send(sender, "usage_ranksystem");
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            onReload.run();
            lang.send(sender, "reload");
            return true;
        }
        if (args[0].equalsIgnoreCase("season")) {
            handleSeason(sender, args);
            return true;
        }

        DatabaseManager.AdjustMode mode = AdminActions.parseMode(args[0]);
        if (mode == null || args.length < 3) {
            lang.send(sender, "usage_ranksystem");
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

    private void handleSeason(@NotNull CommandSender sender, @NotNull String[] args) {
        if (!seasons.isEnabled()) {
            lang.send(sender, "season_disabled");
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("reset")) {
            if (args.length >= 3 && args[2].equalsIgnoreCase("confirm")) {
                if (!seasons.reset(sender)) {
                    lang.send(sender, "season_busy");
                }
            } else {
                lang.send(sender, "season_reset_confirm");
            }
            return;
        }
        lang.send(sender, "season_info", "%season%", String.valueOf(seasons.number()));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return TabUtil.filter(SUBCOMMANDS, args[0]);
        }
        if (args.length == 2 && AdminActions.parseMode(args[0]) != null) {
            return TabUtil.players(args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("season")) {
            return TabUtil.filter(Collections.singletonList("reset"), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("season") && args[1].equalsIgnoreCase("reset")) {
            return TabUtil.filter(Collections.singletonList("confirm"), args[2]);
        }
        return Collections.emptyList();
    }
}
