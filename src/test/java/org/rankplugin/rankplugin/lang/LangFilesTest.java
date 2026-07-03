package org.rankplugin.rankplugin.lang;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every bundled locale must parse as valid MiniMessage, with placeholders substituted. */
class LangFilesTest {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern PLACEHOLDER = Pattern.compile("%[a-z_]+%");

    private static YamlConfiguration loadLocale(String code) {
        InputStream in = LangFilesTest.class.getResourceAsStream("/lang/" + code + ".yml");
        assertNotNull(in, "missing bundled locale: " + code);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru", "ua", "zh", "ko", "ja", "cs", "it", "pl", "fr", "es",
            "hi", "id", "ro", "pt", "pt_br", "be"})
    void everyMessageIsValidMiniMessage(String code) {
        YamlConfiguration cfg = loadLocale(code);
        String prefix = cfg.getString("prefix", "");
        ConfigurationSection messages = cfg.getConfigurationSection("messages");
        assertNotNull(messages, code + ".yml has no messages section");

        for (String key : messages.getKeys(false)) {
            String raw = messages.getString(key);
            assertNotNull(raw, code + ": null message for " + key);
            // Substitute %prefix% then any remaining %placeholder% with a dummy value, like at runtime.
            String resolved = PLACEHOLDER.matcher(raw.replace("%prefix%", prefix)).replaceAll("X");
            assertDoesNotThrow(() -> MM.deserialize(resolved),
                    () -> code + ".yml -> messages." + key + " is not valid MiniMessage: " + resolved);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "ru", "ua", "zh", "ko", "ja", "cs", "it", "pl", "fr", "es",
            "hi", "id", "ro", "pt", "pt_br", "be"})
    void allRequiredKeysPresent(String code) {
        ConfigurationSection messages = loadLocale(code).getConfigurationSection("messages");
        assertNotNull(messages);
        String[] required = {
                "join", "join_first", "kill", "death", "killstreak", "rank", "rank_other",
                "rank_ranked", "rank_other_ranked", "stats_self", "stats_other",
                "top_header", "top_entry", "top_empty",
                "score_set", "score_add", "score_take", "reset_success", "reset_target",
                "usage_ranksystem", "usage_rank_admin", "reset_usage", "reload",
                "player_not_found", "invalid_number", "players_only", "no_permission", "db_error",
                "season_disabled", "season_info", "season_reset_confirm", "season_busy", "season_reset_done"
        };
        for (String key : required) {
            assertTrue(messages.contains(key), code + ".yml is missing message: " + key);
        }
    }
}
