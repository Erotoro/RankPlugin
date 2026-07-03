package org.rankplugin.rankplugin.gui;

import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

/**
 * The {@link InventoryHolder} that tags a leaderboard inventory, so the click listener can recognise
 * one of our menus and read which board / page it is showing. Immutable apart from the backing
 * inventory, which is attached right after creation.
 */
public final class LeaderboardMenu implements InventoryHolder {

    private final StatBoard board;
    private final int page;
    private final boolean hasNext;
    private Inventory inventory;

    public LeaderboardMenu(@NotNull StatBoard board, int page, boolean hasNext) {
        this.board = board;
        this.page = page;
        this.hasNext = hasNext;
    }

    @NotNull
    public StatBoard board() {
        return board;
    }

    public int page() {
        return page;
    }

    public boolean hasNext() {
        return hasNext;
    }

    void attach(@NotNull Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    /** Convenience: is the given clicker currently the (single) viewer we built this for? */
    public boolean isViewing(@NotNull HumanEntity who) {
        return inventory != null && inventory.getViewers().contains(who);
    }
}
