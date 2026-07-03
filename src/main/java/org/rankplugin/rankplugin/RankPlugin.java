package org.rankplugin.rankplugin;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.rankplugin.rankplugin.command.AdminActions;
import org.rankplugin.rankplugin.command.RankCommand;
import org.rankplugin.rankplugin.command.RankScoreCommand;
import org.rankplugin.rankplugin.command.RankSystemCommand;
import org.rankplugin.rankplugin.command.ResetCommand;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.gui.LeaderboardGui;
import org.rankplugin.rankplugin.gui.LeaderboardListener;
import org.rankplugin.rankplugin.hook.RankExpansion;
import org.rankplugin.rankplugin.hook.VaultHook;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.listener.PlayerListener;
import org.rankplugin.rankplugin.service.RewardService;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.service.SeasonService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;

public final class RankPlugin extends JavaPlugin {

    // Supported Minecraft range, inclusive, checked at major.minor granularity (patch releases in a
    // minor line share the same plugin API). Only drives a console warning — never blocks loading.
    private static final String MIN_VERSION = "1.16";
    private static final String MAX_VERSION = "26.2";
    private static final int[] MIN_VERSION_PARTS = parseVersion(MIN_VERSION);
    private static final int[] MAX_VERSION_PARTS = parseVersion(MAX_VERSION);

    private final Settings settings = new Settings();
    private LanguageManager lang;
    private DatabaseManager database;
    private ScoreService scores;
    private RewardService rewards;
    private SeasonService seasons;
    private LeaderboardGui leaderboardGui;
    private BukkitTask autoSaveTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings.load(getConfig());

        lang = new LanguageManager(this);
        lang.load(settings.language);

        String bukkitVersion = Bukkit.getBukkitVersion();
        if (!isSupportedVersion(bukkitVersion)) {
            getLogger().warning("RankPlugin targets Minecraft " + MIN_VERSION + " to " + MAX_VERSION
                    + ". Your version (" + bukkitVersion + ") may behave unexpectedly.");
        }

        database = new DatabaseManager(this, settings);
        try {
            database.init();
        } catch (SQLException e) {
            getLogger().severe("Could not initialise the database: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        scores = new ScoreService(this, database, settings, lang);
        rewards = new RewardService(lang, setupVault(), Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null);
        seasons = new SeasonService(this, database, scores, settings, lang, rewards);
        seasons.load();
        leaderboardGui = new LeaderboardGui(database, scores, settings);

        // Load anyone already online (e.g. after a /reload) without spamming join messages.
        Bukkit.getOnlinePlayers().forEach(p -> scores.loadAsync(p, (score, firstJoin) -> { }));

        getServer().getPluginManager().registerEvents(new PlayerListener(scores, settings, lang, rewards), this);
        getServer().getPluginManager().registerEvents(new LeaderboardListener(leaderboardGui), this);
        registerCommands();
        registerPlaceholders();
        startAutoSave();
        seasons.startAutoReset();
        scores.refreshLeaderboardAsync();

        getLogger().info("RankPlugin enabled.");
    }

    @Override
    public void onDisable() {
        if (autoSaveTask != null) {
            autoSaveTask.cancel();
            autoSaveTask = null;
        }
        if (seasons != null) {
            seasons.stopAutoReset();
        }
        if (database != null) {
            // Flush the live cache and close the connection; this awaits the background worker.
            database.shutdown(scores != null ? scores.snapshotAll() : java.util.Collections.emptyMap());
        }
        if (lang != null) {
            lang.close();
        }
        getLogger().info("RankPlugin disabled.");
    }

    /** Re-read config.yml and the active language file. Used by {@code /ranksystem reload}. */
    public void reloadPlugin() {
        reloadConfig();
        settings.load(getConfig());
        lang.load(settings.language);
        if (autoSaveTask != null) {
            autoSaveTask.cancel();
        }
        startAutoSave();
        if (seasons != null) {
            seasons.startAutoReset();
        }
    }

    /** Resolve a Vault economy provider, or {@code null} when Vault/economy is not installed. */
    @Nullable
    private VaultHook setupVault() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return null;
        }
        VaultHook hook = VaultHook.setup(this);
        getLogger().info(hook != null
                ? "Vault economy hooked; money rewards are available."
                : "Vault found but no economy provider is registered; money rewards are disabled.");
        return hook;
    }

    private void registerCommands() {
        AdminActions actions = new AdminActions(scores, settings, lang, database, rewards);
        RankCommand rank = new RankCommand(scores, settings, lang, database, actions, leaderboardGui);
        bind("rank", rank, rank);
        bind("rankscore", new RankScoreCommand(scores, lang), null);
        RankSystemCommand admin = new RankSystemCommand(lang, actions, seasons, this::reloadPlugin);
        bind("ranksystem", admin, admin);
        ResetCommand reset = new ResetCommand(lang, actions);
        bind("reset", reset, reset);
    }

    private void bind(@NotNull String name, @NotNull CommandExecutor executor, @Nullable TabCompleter completer) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().warning("Command '" + name + "' is missing from plugin.yml; skipping.");
            return;
        }
        command.setExecutor(executor);
        if (completer != null) {
            command.setTabCompleter(completer);
        }
    }

    private void registerPlaceholders() {
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new RankExpansion(this, scores, settings, seasons).register();
            getLogger().info("PlaceholderAPI hook registered (score, kills, deaths, kdr, streak, rank, top_*).");
        } else {
            getLogger().info("PlaceholderAPI not found; placeholders are disabled (plugin still works).");
        }
    }

    private void startAutoSave() {
        if (settings.saveIntervalMinutes <= 0) {
            return;
        }
        long period = settings.saveIntervalMinutes * 60L * 20L; // minutes -> ticks
        autoSaveTask = getServer().getScheduler().runTaskTimer(this, () -> {
            scores.saveAllAsync();
            scores.refreshLeaderboardAsync();
        }, period, period);
    }

    // --- Version helpers -------------------------------------------------

    static boolean isSupportedVersion(@NotNull String bukkitVersion) {
        String versionNumber = bukkitVersion.split("-")[0]; // strip "-R0.1-SNAPSHOT"
        int[] current = parseVersion(versionNumber);
        if (current == null) {
            return false;
        }
        return compareMajorMinor(current, MIN_VERSION_PARTS) >= 0
                && compareMajorMinor(current, MAX_VERSION_PARTS) <= 0;
    }

    /**
     * Parse the leading {@code major.minor} of a version string. The patch and any suffix are
     * ignored, so dev-build strings such as {@code 26.2.build.40} still resolve to {@code 26.2}.
     * Returns {@code null} when major or minor are missing or non-numeric.
     */
    private static int[] parseVersion(@NotNull String version) {
        String[] parts = version.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            int major = Integer.parseInt(parts[0].trim());
            int minor = Integer.parseInt(parts[1].trim());
            return new int[]{major, minor};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Compare two parsed versions by major then minor only; patch differences are ignored. */
    private static int compareMajorMinor(@NotNull int[] a, @NotNull int[] b) {
        if (a[0] != b[0]) {
            return Integer.compare(a[0], b[0]);
        }
        return Integer.compare(a[1], b[1]);
    }
}
