package org.rankplugin.rankplugin.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.ScoreEntry;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * PlaceholderAPI expansion. Provides:
 * <ul>
 *   <li>{@code %ranksystem_score%} — the player's current points</li>
 *   <li>{@code %ranksystem_top_<n>_name%} / {@code %ranksystem_top_<n>_score%} — leaderboard slots</li>
 * </ul>
 */
public final class RankExpansion extends PlaceholderExpansion {

    private final JavaPlugin plugin;
    private final ScoreService scores;

    public RankExpansion(@NotNull JavaPlugin plugin, @NotNull ScoreService scores) {
        this.plugin = plugin;
        this.scores = scores;
    }

    @Override
    public boolean persist() {
        return true; // survive /papi reload
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "ranksystem";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (params.equalsIgnoreCase("score")) {
            if (player != null && scores.isLoaded(player.getUniqueId())) {
                return String.valueOf(scores.get(player.getUniqueId()));
            }
            return "0";
        }

        // %ranksystem_top_<n>_name% / %ranksystem_top_<n>_score%
        if (params.toLowerCase().startsWith("top_")) {
            return resolveTop(params.substring("top_".length()));
        }
        return null;
    }

    private String resolveTop(@NotNull String rest) {
        int sep = rest.lastIndexOf('_');
        if (sep <= 0) {
            return null;
        }
        String numberPart = rest.substring(0, sep);
        String field = rest.substring(sep + 1).toLowerCase();
        int position;
        try {
            position = Integer.parseInt(numberPart);
        } catch (NumberFormatException e) {
            return null;
        }
        List<ScoreEntry> top = scores.cachedLeaderboard();
        if (position < 1 || position > top.size()) {
            return field.equals("score") ? "0" : "";
        }
        ScoreEntry entry = top.get(position - 1);
        if (field.equals("name")) {
            return entry.name() == null ? "" : entry.name();
        }
        if (field.equals("score")) {
            return String.valueOf(entry.score());
        }
        return null;
    }
}
