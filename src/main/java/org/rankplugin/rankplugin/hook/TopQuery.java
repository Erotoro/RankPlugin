package org.rankplugin.rankplugin.hook;

import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Parses the tail of a {@code %ranksystem_top_...%} placeholder into a board, a 1-based position and
 * a field. Kept free of any Bukkit/PlaceholderAPI types so it can be unit-tested in isolation.
 *
 * <p>Two grammars are accepted (the argument is what follows {@code top_}):
 * <ul>
 *   <li>{@code <n>_<field>} — legacy score leaderboard, e.g. {@code 1_name}, {@code 1_score}</li>
 *   <li>{@code <board>_<n>_<field>} — any board, e.g. {@code kills_1_name}, {@code kdr_2_value}</li>
 * </ul>
 */
public final class TopQuery {

    private final StatBoard board;
    private final int position;
    private final String field;

    private TopQuery(StatBoard board, int position, String field) {
        this.board = board;
        this.position = position;
        this.field = field;
    }

    @NotNull
    public StatBoard board() {
        return board;
    }

    /** 1-based leaderboard position. */
    public int position() {
        return position;
    }

    @NotNull
    public String field() {
        return field;
    }

    /** Parse the placeholder tail, or return {@code null} when it is malformed. */
    @Nullable
    public static TopQuery parse(@NotNull String rest) {
        String[] parts = rest.toLowerCase().split("_");
        if (parts.length == 2) {
            Integer pos = positiveInt(parts[0]);
            return pos == null ? null : new TopQuery(StatBoard.SCORE, pos, parts[1]);
        }
        if (parts.length == 3) {
            StatBoard board = StatBoard.byId(parts[0]);
            Integer pos = positiveInt(parts[1]);
            if (board == null || pos == null) {
                return null;
            }
            return new TopQuery(board, pos, parts[2]);
        }
        return null;
    }

    @Nullable
    private static Integer positiveInt(@NotNull String raw) {
        try {
            int value = Integer.parseInt(raw);
            return value >= 1 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
