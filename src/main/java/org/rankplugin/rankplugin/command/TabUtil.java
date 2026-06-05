package org.rankplugin.rankplugin.command;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

final class TabUtil {

    private TabUtil() {
    }

    /** Online player names plus the given literals, filtered by the current (case-insensitive) prefix. */
    static List<String> players(@NotNull String current, @NotNull String... extras) {
        List<String> options = new ArrayList<>();
        for (String extra : extras) {
            options.add(extra);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            options.add(p.getName());
        }
        return filter(options, current);
    }

    static List<String> filter(@NotNull List<String> options, @NotNull String current) {
        String lower = current.toLowerCase();
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase().startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }
}
