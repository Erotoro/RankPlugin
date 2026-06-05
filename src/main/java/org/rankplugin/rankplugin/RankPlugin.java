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
import org.rankplugin.rankplugin.hook.RankExpansion;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.listener.PlayerListener;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;

public final class RankPlugin extends JavaPlugin {

    // Supported Minecraft range, inclusive. Only drives a console warning — never blocks loading.
    private static final String MIN_VERSION = "1.16";
    private static final String MAX_VERSION = "26.1.2";
    private static final int[] MIN_VERSION_PARTS = parseVersion(MIN_VERSION);
    private static final int[] MAX_VERSION_PARTS = parseVersion(MAX_VERSION);

    private final Settings settings = new Settings();
    private LanguageManager lang;
    private DatabaseManager database;
    private ScoreService scores;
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

        // Load anyone already online (e.g. after a /reload) without spamming join messages.
        Bukkit.getOnlinePlayers().forEach(p -> scores.loadAsync(p, ignored -> { }));

        getServer().getPluginManager().registerEvents(new PlayerListener(scores, settings, lang), this);
        registerCommands();
        registerPlaceholders();
        startAutoSave();
        scores.refreshLeaderboardAsync();

        getLogger().info("RankPlugin enabled.");
    }

    @Override
    public void onDisable() {
        if (autoSaveTask != null) {
            autoSaveTask.cancel();
            autoSaveTask = null;
        }
        if (database != null) {
            // Flush the live cache and close the connection; this awaits the background worker.
            if (scores != null) {
                database.shutdown(scores.snapshotScores(), scores.snapshotNames());
            } else {
                database.shutdown(java.util.Collections.emptyMap(), java.util.Collections.emptyMap());
            }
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
    }

    private void registerCommands() {
        AdminActions actions = new AdminActions(scores, settings, lang, database);
        RankCommand rank = new RankCommand(scores, settings, lang, database, actions);
        bind("rank", rank, rank);
        bind("rankscore", new RankScoreCommand(scores, lang), null);
        RankSystemCommand admin = new RankSystemCommand(lang, actions, this::reloadPlugin);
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
            new RankExpansion(this, scores).register();
            getLogger().info("PlaceholderAPI hook registered (%ranksystem_score%, %ranksystem_top_*%).");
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
        return compareVersions(current, MIN_VERSION_PARTS) >= 0
                && compareVersions(current, MAX_VERSION_PARTS) <= 0;
    }

    private static int[] parseVersion(@NotNull String version) {
        String[] parts = version.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        int[] out = new int[]{0, 0, 0};
        try {
            for (int i = 0; i < 3 && i < parts.length; i++) {
                out[i] = Integer.parseInt(parts[i].trim());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    private static int compareVersions(@NotNull int[] a, @NotNull int[] b) {
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return Integer.compare(a[i], b[i]);
            }
        }
        return 0;
    }
}
