package org.rankplugin.rankplugin.lang;

import net.kyori.adventure.platform.bukkit.BukkitAudiences;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Loads messages from {@code lang/<code>.yml} and renders them with MiniMessage, so configs can use
 * modern tags (hex colours, gradients, hover/click) on both Spigot and Paper. Bundled locales
 * (en, ru, ua) are written to the data folder on first run; jar defaults back-fill any deleted key
 * so a missing message never produces a raw "null" in chat.
 */
public final class LanguageManager {

    private static final String[] BUNDLED_LOCALES = {
            "en", "ru", "ua",
            "zh", "ko", "ja", "cs", "it", "pl", "fr", "es",
            "hi", "id", "ro", "pt", "pt_br", "be"
    };
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final JavaPlugin plugin;
    private final BukkitAudiences audiences;
    private FileConfiguration messages;
    private String prefix = "";

    public LanguageManager(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
        this.audiences = BukkitAudiences.create(plugin);
    }

    public void load(@NotNull String language) {
        File langDir = new File(plugin.getDataFolder(), "lang");
        if (!langDir.exists() && !langDir.mkdirs()) {
            plugin.getLogger().warning("Could not create lang directory.");
        }
        for (String code : BUNDLED_LOCALES) {
            if (plugin.getResource("lang/" + code + ".yml") != null
                    && !new File(langDir, code + ".yml").exists()) {
                plugin.saveResource("lang/" + code + ".yml", false);
            }
        }

        File file = new File(langDir, language + ".yml");
        if (!file.exists()) {
            plugin.getLogger().warning("Language '" + language + "' not found, falling back to 'en'.");
            file = new File(langDir, "en.yml");
        }
        messages = YamlConfiguration.loadConfiguration(file);

        String defLocale = file.getName().equals(language + ".yml") ? language : "en";
        InputStream defStream = plugin.getResource("lang/" + defLocale + ".yml");
        if (defStream == null) {
            defStream = plugin.getResource("lang/en.yml");
        }
        if (defStream != null) {
            messages.setDefaults(YamlConfiguration.loadConfiguration(
                    new InputStreamReader(defStream, StandardCharsets.UTF_8)));
        }

        prefix = messages.getString("prefix", "");
    }

    /** Render a message into a Component with %prefix% resolved and placeholder pairs replaced. */
    public Component component(@NotNull String key, @NotNull String... pairs) {
        String raw = messages.getString("messages." + key);
        if (raw == null) {
            return Component.text("Missing message: " + key);
        }
        raw = raw.replace("%prefix%", prefix);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            raw = raw.replace(pairs[i], pairs[i + 1]);
        }
        return MM.deserialize(raw);
    }

    /** Send a message; blank templates are skipped so an empty string disables a line. */
    public void send(@NotNull CommandSender target, @NotNull String key, @NotNull String... pairs) {
        String raw = messages.getString("messages." + key);
        if (raw != null && raw.replace("%prefix%", "").trim().isEmpty()) {
            return;
        }
        audiences.sender(target).sendMessage(component(key, pairs));
    }

    /**
     * Send an arbitrary MiniMessage string (not a lang key) after resolving {@code %prefix%} and the
     * given placeholder pairs. Blank results are skipped. Used for config-defined reward/season text.
     */
    public void sendRaw(@NotNull CommandSender target, @NotNull String rawMiniMessage, @NotNull String... pairs) {
        String raw = rawMiniMessage.replace("%prefix%", prefix);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            raw = raw.replace(pairs[i], pairs[i + 1]);
        }
        if (raw.trim().isEmpty()) {
            return;
        }
        audiences.sender(target).sendMessage(MM.deserialize(raw));
    }

    /** Broadcast an arbitrary MiniMessage string to everyone; blank results are skipped. */
    public void broadcastRaw(@NotNull String rawMiniMessage, @NotNull String... pairs) {
        String raw = rawMiniMessage.replace("%prefix%", prefix);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            raw = raw.replace(pairs[i], pairs[i + 1]);
        }
        if (raw.trim().isEmpty()) {
            return;
        }
        audiences.all().sendMessage(MM.deserialize(raw));
    }

    /** Broadcast a message to every online player and the console. */
    public void broadcast(@NotNull String key, @NotNull String... pairs) {
        String raw = messages.getString("messages." + key);
        if (raw == null || raw.replace("%prefix%", "").trim().isEmpty()) {
            return;
        }
        audiences.all().sendMessage(component(key, pairs));
    }

    public void close() {
        audiences.close();
    }
}
