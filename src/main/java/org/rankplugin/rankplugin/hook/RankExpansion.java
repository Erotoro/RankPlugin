package org.rankplugin.rankplugin.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.service.SeasonService;
import org.rankplugin.rankplugin.storage.PlayerStats;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * PlaceholderAPI expansion for {@code %ranksystem_...%}. Provides:
 * <ul>
 *   <li>Per-player stats: {@code score}, {@code kills}, {@code deaths}, {@code kdr},
 *       {@code killstreak}, {@code max_killstreak}</li>
 *   <li>Named ranks (only when the ranks layer is enabled): {@code rank}, {@code rank_color},
 *       {@code next_rank}, {@code next_score}, {@code progress}, {@code progress_bar}</li>
 *   <li>Leaderboards: {@code top_<n>_<field>} (score board) and
 *       {@code top_<board>_<n>_<field>} for board ∈ {score, kills, deaths, kdr, streak}</li>
 * </ul>
 */
public final class RankExpansion extends PlaceholderExpansion {

    private final JavaPlugin plugin;
    private final ScoreService scores;
    private final Settings settings;
    private final SeasonService seasons;

    public RankExpansion(@NotNull JavaPlugin plugin, @NotNull ScoreService scores,
                         @NotNull Settings settings, @NotNull SeasonService seasons) {
        this.plugin = plugin;
        this.scores = scores;
        this.settings = settings;
        this.seasons = seasons;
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
        String key = params.toLowerCase();

        if (key.startsWith("top_")) {
            return resolveTop(params.substring("top_".length()));
        }

        if (key.equals("season")) {
            return String.valueOf(seasons.number());
        }

        UUID id = player != null ? player.getUniqueId() : null;
        boolean loaded = id != null && scores.isLoaded(id);
        int score = loaded ? scores.get(id) : 0;

        switch (key) {
            case "score":          return String.valueOf(score);
            case "kills":          return String.valueOf(loaded ? scores.getKills(id) : 0);
            case "deaths":         return String.valueOf(loaded ? scores.getDeaths(id) : 0);
            case "kdr":            return loaded
                    ? PlayerStats.formatKdr(scores.getKills(id), scores.getDeaths(id)) : "0.00";
            case "killstreak":     return String.valueOf(loaded ? scores.getStreak(id) : 0);
            case "max_killstreak": return String.valueOf(loaded ? scores.getMaxStreak(id) : 0);
            case "rank":
            case "rank_color":
            case "next_rank":
            case "next_score":
            case "progress":
            case "progress_bar":
                return resolveRank(key, score);
            default:
                return null;
        }
    }

    /** Rank-layer placeholders. Returns an empty string when the layer is switched off. */
    private String resolveRank(@NotNull String key, int score) {
        if (!settings.ranksActive()) {
            return "";
        }
        switch (key) {
            case "rank": {
                Rank current = settings.rankFor(score);
                return current != null ? current.display() : "";
            }
            case "rank_color": {
                Rank current = settings.rankFor(score);
                return current != null ? current.color() : "";
            }
            case "next_rank": {
                Rank next = settings.nextRank(score);
                return next != null ? next.display() : settings.maxRankText;
            }
            case "next_score": {
                Rank next = settings.nextRank(score);
                return next != null ? String.valueOf(next.minScore()) : "";
            }
            case "progress":
                return String.valueOf(settings.progressPercent(score));
            case "progress_bar":
                return settings.progressBar(score);
            default:
                return "";
        }
    }

    private String resolveTop(@NotNull String rest) {
        TopQuery query = TopQuery.parse(rest);
        if (query == null) {
            return null;
        }
        List<PlayerStats> top = scores.cachedBoard(query.board());
        String field = query.field();
        if (query.position() > top.size()) {
            return field.equals("name") ? "" : "0";
        }
        PlayerStats entry = top.get(query.position() - 1);
        switch (field) {
            case "name":   return entry.name() == null ? "" : entry.name();
            case "score":  return String.valueOf(entry.score());
            case "kills":  return String.valueOf(entry.kills());
            case "deaths": return String.valueOf(entry.deaths());
            case "kdr":    return PlayerStats.formatKdr(entry.kills(), entry.deaths());
            case "streak": return String.valueOf(entry.maxStreak());
            case "value":  return boardValue(query.board(), entry);
            default:       return null;
        }
    }

    /** The natural metric of a board, used by the generic {@code ..._value} field. */
    private String boardValue(@NotNull StatBoard board, @NotNull PlayerStats entry) {
        switch (board) {
            case KILLS:  return String.valueOf(entry.kills());
            case DEATHS: return String.valueOf(entry.deaths());
            case KDR:    return PlayerStats.formatKdr(entry.kills(), entry.deaths());
            case STREAK: return String.valueOf(entry.maxStreak());
            case SCORE:
            default:     return String.valueOf(entry.score());
        }
    }
}
