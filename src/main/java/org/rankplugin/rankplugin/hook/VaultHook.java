package org.rankplugin.rankplugin.hook;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Thin bridge to a Vault economy. Constructed only when the Vault plugin is present (see the guard
 * in the caller), so the {@code net.milkbowl.*} classes are never touched on servers without Vault.
 */
public final class VaultHook {

    private final Economy economy;

    private VaultHook(@NotNull Economy economy) {
        this.economy = economy;
    }

    /** Resolve the registered economy provider, or {@code null} if none is available. */
    @Nullable
    public static VaultHook setup(@NotNull JavaPlugin plugin) {
        RegisteredServiceProvider<Economy> rsp =
                plugin.getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return null;
        }
        return new VaultHook(rsp.getProvider());
    }

    /** Deposit money to the (online or offline) player. No-op for non-positive amounts. */
    public void deposit(@NotNull OfflinePlayer player, double amount) {
        if (amount > 0) {
            economy.depositPlayer(player, amount);
        }
    }
}
