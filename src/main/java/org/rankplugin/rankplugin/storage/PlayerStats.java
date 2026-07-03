package org.rankplugin.rankplugin.storage;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.UUID;

/**
 * Immutable snapshot of a single player's persisted stats. Used for database I/O, leaderboard rows
 * and shutdown snapshots. Kill/Death ratio is derived, never stored.
 */
public final class PlayerStats {

    private final UUID uuid;
    private final String name;
    private final int score;
    private final int kills;
    private final int deaths;
    private final int maxStreak;

    public PlayerStats(@Nullable UUID uuid, @Nullable String name,
                       int score, int kills, int deaths, int maxStreak) {
        this.uuid = uuid;
        this.name = name;
        this.score = score;
        this.kills = kills;
        this.deaths = deaths;
        this.maxStreak = maxStreak;
    }

    @Nullable
    public UUID uuid() {
        return uuid;
    }

    @Nullable
    public String name() {
        return name;
    }

    public int score() {
        return score;
    }

    public int kills() {
        return kills;
    }

    public int deaths() {
        return deaths;
    }

    public int maxStreak() {
        return maxStreak;
    }

    /** Kill/Death ratio, treating zero deaths as one so a flawless record is simply the kill count. */
    public double kdr() {
        return kdr(kills, deaths);
    }

    /** Kill/Death ratio, treating zero deaths as one so a flawless record is simply the kill count. */
    public static double kdr(int kills, int deaths) {
        return deaths <= 0 ? kills : (double) kills / deaths;
    }

    /** KDR rendered with two decimals and a locale-independent dot (e.g. {@code "2.50"}). */
    public static String formatKdr(int kills, int deaths) {
        return String.format(Locale.US, "%.2f", kdr(kills, deaths));
    }
}
