package org.rankplugin.rankplugin.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An immutable named rank / league. A player holds the highest rank whose {@link #minScore} they
 * have reached. {@link #display} and {@link #color} are stored as raw MiniMessage so they can carry
 * colours, gradients and formatting; they are only rendered when actually shown to a player.
 */
public final class Rank {

    private final String id;
    private final int minScore;
    private final String display;
    private final String color;
    private final Reward reward;

    public Rank(@NotNull String id, int minScore, @NotNull String display, @NotNull String color,
                @Nullable Reward reward) {
        this.id = id;
        this.minScore = minScore;
        this.display = display;
        this.color = color;
        this.reward = reward;
    }

    @NotNull
    public String id() {
        return id;
    }

    public int minScore() {
        return minScore;
    }

    /** The rank name as raw MiniMessage (e.g. {@code <gradient:#ffd700:#ff8c00>Gold</gradient>}). */
    @NotNull
    public String display() {
        return display;
    }

    /** A standalone colour tag (e.g. {@code <gold>}), exposed via {@code %ranksystem_rank_color%}. */
    @NotNull
    public String color() {
        return color;
    }

    /** The reward granted when a player first reaches this rank, or {@code null} if none configured. */
    @Nullable
    public Reward reward() {
        return reward;
    }
}
