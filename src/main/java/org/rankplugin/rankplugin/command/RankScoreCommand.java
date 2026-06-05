package org.rankplugin.rankplugin.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.ScoreService;
import org.jetbrains.annotations.NotNull;

/** {@code /rankscore} — prints only the raw number, handy for command blocks / holograms. */
public final class RankScoreCommand implements CommandExecutor {

    private final ScoreService scores;
    private final LanguageManager lang;

    public RankScoreCommand(@NotNull ScoreService scores, @NotNull LanguageManager lang) {
        this.scores = scores;
        this.lang = lang;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player)) {
            lang.send(sender, "players_only");
            return true;
        }
        Player p = (Player) sender;
        p.sendMessage(String.valueOf(scores.get(p.getUniqueId())));
        return true;
    }
}
