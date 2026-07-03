package org.rankplugin.rankplugin.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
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

    // Whether to greet players on join (covers both 'join' and 'join_first').
    public boolean joinMessageEnabled = true;

    // Named ranks / leagues. Optional layer, off by default.
    public boolean ranksEnabled = false;
    public String maxRankText = "";
    // Sorted ascending by min-score; empty when the feature is off or misconfigured.
    public List<Rank> ranks = Collections.emptyList();
    public int progressBarLength = 10;
    public String progressBarSymbol = "|";
    public String progressBarCompletedColor = "<green>";
    public String progressBarRemainingColor = "<dark_gray>";

    // Rewards for rank-ups and kill milestones. Optional, off by default.
    public boolean rewardsEnabled = false;
    // Exact total-kill count -> reward.
    public Map<Integer, Reward> milestoneAt = Collections.emptyMap();
    public int milestoneEvery = 0;                 // 0 = repeating milestone off
    public Reward milestoneEveryReward = null;

    // Seasons. Optional, off by default.
    public boolean seasonEnabled = false;
    public boolean seasonResetStats = false;
    public int seasonAutoResetDays = 0;            // 0 = manual reset only
    public Map<Integer, Reward> seasonRewards = Collections.emptyMap(); // leaderboard position -> prize
    public String seasonStartBroadcast = "";
    public String seasonEndBroadcast = "";

    // GUI leaderboard (/rank top for players). Optional, off by default; text top is the fallback.
    public boolean guiEnabled = false;
    public String guiTitle = "<dark_gray>Leaderboard <gray>» %board%";
    public String guiEntryName = "<yellow>#%position% <white>%player%";
    public List<String> guiEntryLore = defaultGuiLore();
    public Map<String, String> guiBoards = defaultGuiBoards();
    public String guiPreviousPage = "<yellow>« Previous";
    public String guiNextPage = "<yellow>Next »";
    public String guiYourPosition = "<gold>Your position: <yellow>#%position%";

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
        joinMessageEnabled = c.getBoolean("join-message", true);

        loadRanks(c);
        loadRewards(c);
        loadSeason(c);
        loadGui(c);
    }

    private static List<String> defaultGuiLore() {
        return Arrays.asList(
                "<gray>Rank: %rank%",
                "<gray>Score: <aqua>%score%",
                "<gray>Kills: <green>%kills%  <gray>Deaths: <red>%deaths%",
                "<gray>KDR: <yellow>%kdr%  <gray>Best streak: <aqua>%streak%");
    }

    private static Map<String, String> defaultGuiBoards() {
        Map<String, String> boards = new LinkedHashMap<>();
        boards.put("score", "Score");
        boards.put("kills", "Kills");
        boards.put("deaths", "Deaths");
        boards.put("kdr", "KDR");
        boards.put("streak", "Streak");
        return boards;
    }

    private void loadGui(FileConfiguration c) {
        guiEnabled = c.getBoolean("leaderboard.gui.enabled", false);
        guiTitle = c.getString("leaderboard.gui.title", guiTitle);
        guiEntryName = c.getString("leaderboard.gui.entry-name", guiEntryName);
        List<String> lore = c.getStringList("leaderboard.gui.entry-lore");
        guiEntryLore = lore.isEmpty() ? defaultGuiLore() : lore;
        guiPreviousPage = c.getString("leaderboard.gui.previous-page", guiPreviousPage);
        guiNextPage = c.getString("leaderboard.gui.next-page", guiNextPage);
        guiYourPosition = c.getString("leaderboard.gui.your-position", guiYourPosition);

        Map<String, String> boards = defaultGuiBoards();
        ConfigurationSection section = c.getConfigurationSection("leaderboard.gui.boards");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                boards.put(key.toLowerCase(), section.getString(key, key));
            }
        }
        guiBoards = Collections.unmodifiableMap(boards);
    }

    private void loadSeason(FileConfiguration c) {
        seasonEnabled = c.getBoolean("season.enabled", false);
        seasonResetStats = c.getBoolean("season.reset-stats", false);
        seasonAutoResetDays = Math.max(0, c.getInt("season.auto-reset-days", 0));
        seasonStartBroadcast = c.getString("season.start-broadcast", "");
        seasonEndBroadcast = c.getString("season.end-broadcast", "");

        Map<Integer, Reward> prizes = new TreeMap<>();
        ConfigurationSection rewards = c.getConfigurationSection("season.rewards");
        if (rewards != null) {
            for (String key : rewards.getKeys(false)) {
                try {
                    int position = Integer.parseInt(key);
                    Reward reward = Reward.from(rewards.getConfigurationSection(key));
                    if (position >= 1 && reward != null) {
                        prizes.put(position, reward);
                    }
                } catch (NumberFormatException ignored) {
                    // skip non-numeric position keys
                }
            }
        }
        seasonRewards = Collections.unmodifiableMap(prizes);
    }

    /** Highest rewarded leaderboard position, i.e. how many top players a season reset must fetch. */
    public int seasonRewardCount() {
        int max = 0;
        for (int position : seasonRewards.keySet()) {
            max = Math.max(max, position);
        }
        return max;
    }

    private void loadRewards(FileConfiguration c) {
        rewardsEnabled = c.getBoolean("rewards.enabled", false);

        Map<Integer, Reward> at = new TreeMap<>();
        ConfigurationSection milestones = c.getConfigurationSection("rewards.milestones");
        if (milestones != null) {
            for (String key : milestones.getKeys(false)) {
                try {
                    int kills = Integer.parseInt(key);
                    Reward reward = Reward.from(milestones.getConfigurationSection(key));
                    if (kills > 0 && reward != null) {
                        at.put(kills, reward);
                    }
                } catch (NumberFormatException ignored) {
                    // skip non-numeric milestone keys
                }
            }
        }
        milestoneAt = Collections.unmodifiableMap(at);

        milestoneEvery = Math.max(0, c.getInt("rewards.every.count", 0));
        milestoneEveryReward = Reward.from(c.getConfigurationSection("rewards.every"));
    }

    private void loadRanks(FileConfiguration c) {
        ranksEnabled = c.getBoolean("ranks.enabled", false);
        maxRankText = c.getString("ranks.max-rank-text", "");
        progressBarLength = Math.max(1, c.getInt("ranks.progress-bar.length", 10));
        progressBarSymbol = c.getString("ranks.progress-bar.symbol", "|");
        progressBarCompletedColor = c.getString("ranks.progress-bar.completed-color", "<green>");
        progressBarRemainingColor = c.getString("ranks.progress-bar.remaining-color", "<dark_gray>");

        List<Rank> parsed = new ArrayList<>();
        ConfigurationSection tiers = c.getConfigurationSection("ranks.tiers");
        if (tiers != null) {
            for (String id : tiers.getKeys(false)) {
                ConfigurationSection tier = tiers.getConfigurationSection(id);
                if (tier == null) {
                    continue;
                }
                int min = tier.getInt("min-score", 0);
                String display = tier.getString("display", id);
                String color = tier.getString("color", "");
                Reward reward = Reward.from(tier.getConfigurationSection("rewards"));
                parsed.add(new Rank(id, min, display, color, reward));
            }
        }
        parsed.sort(Comparator.comparingInt(Rank::minScore));
        ranks = Collections.unmodifiableList(parsed);
    }

    /** True when the named-rank layer is switched on AND at least one tier is defined. */
    public boolean ranksActive() {
        return ranksEnabled && !ranks.isEmpty();
    }

    /** Index of the highest rank a score qualifies for in {@link #ranks}, or -1 if below every tier. */
    public int rankIndex(int score) {
        int index = -1;
        for (int i = 0; i < ranks.size(); i++) {
            if (score >= ranks.get(i).minScore()) {
                index = i;
            } else {
                break; // ranks are sorted ascending, so no later tier can match either
            }
        }
        return index;
    }

    /** The highest rank a score qualifies for, or {@code null} if it is below every tier. */
    public Rank rankFor(int score) {
        int index = rankIndex(score);
        return index >= 0 ? ranks.get(index) : null;
    }

    /** The next rank above the given score, or {@code null} when already at (or above) the top tier. */
    public Rank nextRank(int score) {
        for (Rank rank : ranks) {
            if (score < rank.minScore()) {
                return rank;
            }
        }
        return null;
    }

    /**
     * Progress toward the next rank as a whole percentage (0–100). Returns 100 when the player is
     * already at the top rank, so a progress bar reads as "full" at the ceiling.
     */
    public int progressPercent(int score) {
        Rank next = nextRank(score);
        if (next == null) {
            return 100;
        }
        Rank current = rankFor(score);
        int floor = current != null ? current.minScore() : 0;
        int span = next.minScore() - floor;
        if (span <= 0) {
            return 100;
        }
        int done = score - floor;
        int percent = (int) Math.floor(done * 100.0 / span);
        return Math.max(0, Math.min(100, percent));
    }

    /** A MiniMessage progress bar (e.g. {@code <green>|||||<dark_gray>|||||}) for the score. */
    public String progressBar(int score) {
        int filled = (int) Math.round(progressBarLength * progressPercent(score) / 100.0);
        filled = Math.max(0, Math.min(progressBarLength, filled));
        StringBuilder sb = new StringBuilder();
        sb.append(progressBarCompletedColor);
        for (int i = 0; i < filled; i++) {
            sb.append(progressBarSymbol);
        }
        sb.append(progressBarRemainingColor);
        for (int i = filled; i < progressBarLength; i++) {
            sb.append(progressBarSymbol);
        }
        return sb.toString();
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
