package org.rankplugin.rankplugin.storage;

import java.util.UUID;

/** Immutable leaderboard / lookup row. */
public final class ScoreEntry {

    private final UUID uuid;
    private final String name;
    private final int score;

    public ScoreEntry(UUID uuid, String name, int score) {
        this.uuid = uuid;
        this.name = name;
        this.score = score;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public int score() {
        return score;
    }
}
