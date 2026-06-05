package org.rankplugin.rankplugin.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.List;

/** {@code /reset <player>} — resets a player's points to the configured initial value (online or offline). */
public final class ResetCommand implements CommandExecutor, TabCompleter {

    private final LanguageManager lang;
    private final AdminActions actions;

    public ResetCommand(@NotNull LanguageManager lang, @NotNull AdminActions actions) {
        this.lang = lang;
        this.actions = actions;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length != 1) {
            lang.send(sender, "reset_usage");
            return true;
        }
        actions.reset(sender, args[0]);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return TabUtil.players(args[0]);
        }
        return Collections.emptyList();
    }
}
