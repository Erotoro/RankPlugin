package org.rankplugin.rankplugin.storage;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A leaderboard dimension. Each board knows the {@code ORDER BY} fragment used to rank players for
 * it. The fragments are compile-time constants (never user input), so they are safe to inline into
 * SQL.
 */
public enum StatBoard {

    SCORE("score DESC", "score"),
    KILLS("kills DESC", "kills"),
    DEATHS("deaths DESC", "deaths"),
    // Zero deaths are treated as one so a flawless player still sorts by their kill count.
    KDR("(kills * 1.0 / CASE WHEN deaths < 1 THEN 1 ELSE deaths END) DESC, kills DESC",
            "(kills * 1.0 / CASE WHEN deaths < 1 THEN 1 ELSE deaths END)"),
    STREAK("max_streak DESC", "max_streak");

    private final String orderBy;
    private final String metric;

    StatBoard(String orderBy, String metric) {
        this.orderBy = orderBy;
        this.metric = metric;
    }

    @NotNull
    public String orderBy() {
        return orderBy;
    }

    /** The value expression this board ranks by (no direction), used to compute a player's position. */
    @NotNull
    public String metric() {
        return metric;
    }

    /** Resolve a board by its lower-case name used in placeholders; {@code null} when unknown. */
    @Nullable
    public static StatBoard byId(@NotNull String id) {
        switch (id.toLowerCase()) {
            case "score":  return SCORE;
            case "kills":  return KILLS;
            case "deaths": return DEATHS;
            case "kdr":    return KDR;
            case "streak": return STREAK;
            default:       return null;
        }
    }
}
