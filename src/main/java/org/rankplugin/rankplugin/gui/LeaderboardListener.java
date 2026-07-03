package org.rankplugin.rankplugin.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * Guards leaderboard menus: cancels every click so items can never be taken, and forwards clicks on
 * our own inventory to {@link LeaderboardGui} for tab/page navigation.
 */
public final class LeaderboardListener implements Listener {

    private final LeaderboardGui gui;

    public LeaderboardListener(@NotNull LeaderboardGui gui) {
        this.gui = gui;
    }

    @EventHandler
    public void onClick(@NotNull InventoryClickEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof LeaderboardMenu)) {
            return;
        }
        event.setCancelled(true); // read-only menu — never let items move
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        // Only react to clicks in the top (menu) inventory, not the player's own inventory.
        if (event.getClickedInventory() == null || event.getClickedInventory().getHolder() != holder) {
            return;
        }
        gui.handleClick((Player) event.getWhoClicked(), (LeaderboardMenu) holder, event.getRawSlot());
    }
}
