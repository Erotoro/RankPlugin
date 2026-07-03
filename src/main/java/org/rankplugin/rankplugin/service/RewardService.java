package org.rankplugin.rankplugin.service;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.rankplugin.rankplugin.config.Reward;
import org.rankplugin.rankplugin.hook.VaultHook;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Executes {@link Reward}s: pays Vault money (when available), dispatches console commands and sends
 * the player the reward message. This class only <em>runs</em> rewards — deciding <em>which</em>
 * reward to grant (rank-up, milestone, season prize) is the caller's job. Must be invoked from the
 * main thread, since it dispatches commands.
 */
public final class RewardService {

    private final LanguageManager lang;
    private final VaultHook vault;   // nullable — no economy installed
    private final boolean papi;

    public RewardService(@NotNull LanguageManager lang, @Nullable VaultHook vault, boolean papi) {
        this.lang = lang;
        this.vault = vault;
        this.papi = papi;
    }

    /** Grant a reward to an online player (money, commands and the reward message). */
    public void give(@NotNull Player player, @Nullable Reward reward, @NotNull String... pairs) {
        if (reward == null || reward.isEmpty()) {
            return;
        }
        if (reward.money() > 0 && vault != null) {
            vault.deposit(player, reward.money());
        }
        dispatch(reward.commands(), player, player.getName(), pairs);
        if (!reward.message().trim().isEmpty()) {
            lang.sendRaw(player, reward.message(), merge(player.getName(), pairs));
        }
    }

    /**
     * Grant a reward to an offline player: money is deposited to their Vault account and commands are
     * run with their name. No message is shown (they are not online).
     */
    public void giveOffline(@NotNull OfflinePlayer player, @NotNull String name,
                            @Nullable Reward reward, @NotNull String... pairs) {
        if (reward == null || reward.isEmpty()) {
            return;
        }
        if (reward.money() > 0 && vault != null) {
            vault.deposit(player, reward.money());
        }
        dispatch(reward.commands(), player, name, pairs);
    }

    private void dispatch(@NotNull List<String> commands, @NotNull OfflinePlayer context,
                          @NotNull String name, @NotNull String... pairs) {
        for (String command : commands) {
            String resolved = apply(command, context, name, pairs);
            if (!resolved.trim().isEmpty()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), resolved);
            }
        }
    }

    private String apply(@NotNull String template, @NotNull OfflinePlayer context,
                         @NotNull String name, @NotNull String... pairs) {
        String out = template.replace("%player%", name);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out = out.replace(pairs[i], pairs[i + 1]);
        }
        if (papi) {
            out = PlaceholderAPI.setPlaceholders(context, out);
        }
        return out;
    }

    /** Prepend the {@code %player%} pair so reward messages can use it alongside caller pairs. */
    private static String[] merge(@NotNull String player, @NotNull String[] pairs) {
        String[] out = new String[pairs.length + 2];
        out[0] = "%player%";
        out[1] = player;
        System.arraycopy(pairs, 0, out, 2, pairs.length);
        return out;
    }
}
