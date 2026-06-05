package org.rankplugin.rankplugin.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Map;
import java.util.TreeMap;

/**
 * Strongly-typed snapshot of {@code config.yml}. Reloaded via {@link #load(FileConfiguration)}
 * so the rest of the plugin never touches raw config keys.
 */
public final class Settings {

    public String language = "en";

    public String dbType = "sqlite";
    public String dbFile = "data.db";
    public String dbHost = "localhost";
    public int dbPort = 3306;
    public String dbName = "rankplugin";
    public String dbUser = "user";
    public String dbPassword = "pass";

    public int initialPoints = 100;
    public int pointsAdd = 5;
    public int pointsSubtract = 5;
    public int maxPoints = -1;          // -1 = unlimited
    public boolean allowNegative = false;

    // "fixed" = always add/subtract the values above; "elo" = scale by the rating gap.
    public String pointsMode = "fixed";
    public int eloKFactor = 32;

    public boolean antiFarmEnabled = true;
    public int antiFarmCooldownSeconds = 60;
    public boolean antiFarmSameIp = false;

    public boolean killstreakEnabled = true;
    public boolean killstreakBroadcast = true;
    // streak length -> bonus points, sorted ascending.
    public Map<Integer, Integer> killstreakRewards = new TreeMap<>();

    public int saveIntervalMinutes = 5;
    public int leaderboardSize = 10;

    public void load(FileConfiguration c) {
        language = c.getString("language", "en");

        dbType = c.getString("database.type", "sqlite");
        dbFile = c.getString("database.file", "data.db");
        dbHost = c.getString("database.host", "localhost");
        dbPort = c.getInt("database.port", 3306);
        dbName = c.getString("database.database", "rankplugin");
        dbUser = c.getString("database.username", "user");
        dbPassword = c.getString("database.password", "pass");
        initialPoints = c.getInt("database.initial-points", 100);

        pointsAdd = Math.max(0, c.getInt("points.add", 5));
        pointsSubtract = Math.max(0, c.getInt("points.subtract", 5));
        maxPoints = c.getInt("points.max", -1);
        allowNegative = c.getBoolean("points.allow-negative", false);
        pointsMode = c.getString("points.mode", "fixed");
        eloKFactor = Math.max(1, c.getInt("points.elo.k-factor", 32));

        antiFarmEnabled = c.getBoolean("anti-farm.enabled", true);
        antiFarmCooldownSeconds = Math.max(0, c.getInt("anti-farm.cooldown-seconds", 60));
        antiFarmSameIp = c.getBoolean("anti-farm.check-same-ip", false);

        killstreakEnabled = c.getBoolean("killstreak.enabled", true);
        killstreakBroadcast = c.getBoolean("killstreak.broadcast", true);
        killstreakRewards = new TreeMap<>();
        ConfigurationSection rewards = c.getConfigurationSection("killstreak.rewards");
        if (rewards != null) {
            for (String streakKey : rewards.getKeys(false)) {
                try {
                    int streak = Integer.parseInt(streakKey);
                    int bonus = rewards.getInt(streakKey);
                    if (streak > 0) {
                        killstreakRewards.put(streak, bonus);
                    }
                } catch (NumberFormatException ignored) {
                    // skip non-numeric streak keys
                }
            }
        }

        saveIntervalMinutes = Math.max(0, c.getInt("save.interval-minutes", 5));
        leaderboardSize = Math.max(1, c.getInt("leaderboard.size", 10));
    }

    /** True when kills should use Elo-style scaling instead of fixed add/subtract. */
    public boolean isEloMode() {
        return "elo".equalsIgnoreCase(pointsMode);
    }

    /**
     * Elo-style point swing for a kill, based on the rating gap. Killing a higher-rated player
     * yields more; killing a much weaker one yields the floor of 1. The swing is symmetric, so the
     * killer gains exactly what the victim loses.
     */
    public int eloDelta(int killerScore, int victimScore) {
        double expected = 1.0 / (1.0 + Math.pow(10.0, (victimScore - killerScore) / 400.0));
        int delta = (int) Math.round(eloKFactor * (1.0 - expected));
        return Math.max(1, delta);
    }

    /** Clamp a raw score to the configured min/max bounds. */
    public int clamp(int value) {
        int min = allowNegative ? Integer.MIN_VALUE : 0;
        int max = maxPoints < 0 ? Integer.MAX_VALUE : maxPoints;
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }
}
