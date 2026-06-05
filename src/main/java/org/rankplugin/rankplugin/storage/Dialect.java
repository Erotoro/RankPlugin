package org.rankplugin.rankplugin.storage;

/** SQL flavour. Keeps the (different!) upsert syntax for each backend in one place. */
public enum Dialect {

    SQLITE,
    MYSQL;

    /** Atomic insert-or-update keyed on the uuid primary key. */
    public String upsert() {
        if (this == MYSQL) {
            return "INSERT INTO player_scores(uuid, name, score) VALUES(?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE name = VALUES(name), score = VALUES(score)";
        }
        return "INSERT INTO player_scores(uuid, name, score) VALUES(?, ?, ?) "
                + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, score = excluded.score";
    }
}
