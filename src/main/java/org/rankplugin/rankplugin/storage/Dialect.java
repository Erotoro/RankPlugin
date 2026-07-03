package org.rankplugin.rankplugin.storage;

/** SQL flavour. Keeps the (different!) upsert syntax for each backend in one place. */
public enum Dialect {

    SQLITE,
    MYSQL;

    /** Atomic insert-or-update of the full stat row, keyed on the uuid primary key. */
    public String upsertFull() {
        if (this == MYSQL) {
            return "INSERT INTO player_scores(uuid, name, score, kills, deaths, max_streak) "
                    + "VALUES(?, ?, ?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE name = VALUES(name), score = VALUES(score), "
                    + "kills = VALUES(kills), deaths = VALUES(deaths), max_streak = VALUES(max_streak)";
        }
        return "INSERT INTO player_scores(uuid, name, score, kills, deaths, max_streak) "
                + "VALUES(?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, score = excluded.score, "
                + "kills = excluded.kills, deaths = excluded.deaths, max_streak = excluded.max_streak";
    }

    /** Insert-or-update of a single key/value row in the {@code rank_meta} table. */
    public String upsertMeta() {
        if (this == MYSQL) {
            return "INSERT INTO rank_meta(mkey, mvalue) VALUES(?, ?) "
                    + "ON DUPLICATE KEY UPDATE mvalue = VALUES(mvalue)";
        }
        return "INSERT INTO rank_meta(mkey, mvalue) VALUES(?, ?) "
                + "ON CONFLICT(mkey) DO UPDATE SET mvalue = excluded.mvalue";
    }

    /**
     * Insert-or-update that touches only name and score, leaving the kill/death/streak columns
     * untouched. Used for offline admin point edits so they never wipe a player's combat stats.
     */
    public String upsertScore() {
        if (this == MYSQL) {
            return "INSERT INTO player_scores(uuid, name, score) VALUES(?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE name = VALUES(name), score = VALUES(score)";
        }
        return "INSERT INTO player_scores(uuid, name, score) VALUES(?, ?, ?) "
                + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, score = excluded.score";
    }
}
