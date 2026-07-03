package org.rankplugin.rankplugin.config;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An immutable reward package: an optional Vault money payout, a list of console commands and an
 * optional MiniMessage message shown to the player. Reused by rank-up rewards, kill milestones and
 * end-of-season prizes.
 *
 * <p>Commands and the message support {@code %player%} plus any extra placeholders supplied by the
 * caller; if PlaceholderAPI is installed, its placeholders are expanded too.
 */
public final class Reward {

    private final double money;
    private final List<String> commands;
    private final String message;

    public Reward(double money, @NotNull List<String> commands, @NotNull String message) {
        this.money = money;
        this.commands = Collections.unmodifiableList(new ArrayList<>(commands));
        this.message = message;
    }

    public double money() {
        return money;
    }

    @NotNull
    public List<String> commands() {
        return commands;
    }

    @NotNull
    public String message() {
        return message;
    }

    /** True when this reward would do nothing at all — used to skip empty config blocks. */
    public boolean isEmpty() {
        return money <= 0 && commands.isEmpty() && message.trim().isEmpty();
    }

    /**
     * Build a reward from a config section, or {@code null} when the section is missing or empty.
     * Accepts {@code money} (double), {@code commands} (string list) and {@code message} (string).
     */
    @Nullable
    public static Reward from(@Nullable ConfigurationSection section) {
        if (section == null) {
            return null;
        }
        Reward reward = new Reward(
                section.getDouble("money", 0),
                section.getStringList("commands"),
                section.getString("message", ""));
        return reward.isEmpty() ? null : reward;
    }
}
