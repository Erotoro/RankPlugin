package org.rankplugin.rankplugin.gui;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.service.ScoreService;
import org.rankplugin.rankplugin.storage.DatabaseManager;
import org.rankplugin.rankplugin.storage.PlayerStats;
import org.rankplugin.rankplugin.storage.StatBoard;
import org.jetbrains.annotations.NotNull;

import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and drives the paged, head-based leaderboard menu. Data is fetched asynchronously and the
 * inventory is always assembled and opened on the main thread. Switching board or page simply opens
 * a freshly built menu, which keeps the state model trivial and the title always correct.
 */
public final class LeaderboardGui {

    private static final int SIZE = 54;
    private static final int PAGE_SIZE = 45;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_POSITION = 52;
    private static final int SLOT_NEXT = 53;

    /** Bottom-row tab slots mapped to the board they select. */
    private static final Map<Integer, StatBoard> TAB_SLOTS = new LinkedHashMap<>();
    static {
        TAB_SLOTS.put(46, StatBoard.SCORE);
        TAB_SLOTS.put(47, StatBoard.KILLS);
        TAB_SLOTS.put(48, StatBoard.DEATHS);
        TAB_SLOTS.put(49, StatBoard.KDR);
        TAB_SLOTS.put(50, StatBoard.STREAK);
    }

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final DatabaseManager db;
    private final ScoreService scores;
    private final Settings settings;

    public LeaderboardGui(@NotNull DatabaseManager db, @NotNull ScoreService scores, @NotNull Settings settings) {
        this.db = db;
        this.scores = scores;
        this.settings = settings;
    }

    public boolean isEnabled() {
        return settings.guiEnabled;
    }

    /** Query the board asynchronously, then build and open the menu on the main thread. */
    public void open(@NotNull Player player, @NotNull StatBoard board, int page) {
        int offset = page * PAGE_SIZE;
        db.top(board, PAGE_SIZE, offset)
                .thenCombine(db.positionOf(board, player.getUniqueId()), SimpleImmutableEntry::new)
                .whenComplete((result, error) -> scores.runSync(() -> {
                    if (error != null || result == null || !player.isOnline()) {
                        return;
                    }
                    buildAndOpen(player, board, page, result.getKey(), result.getValue());
                }));
    }

    /** Handle a click on one of our menus (event already cancelled by the listener). */
    public void handleClick(@NotNull Player player, @NotNull LeaderboardMenu menu, int slot) {
        StatBoard tab = TAB_SLOTS.get(slot);
        if (tab != null) {
            if (tab != menu.board()) {
                open(player, tab, 0);
            }
            return;
        }
        if (slot == SLOT_PREV && menu.page() > 0) {
            open(player, menu.board(), menu.page() - 1);
        } else if (slot == SLOT_NEXT && menu.hasNext()) {
            open(player, menu.board(), menu.page() + 1);
        }
    }

    private void buildAndOpen(@NotNull Player player, @NotNull StatBoard board, int page,
                              @NotNull List<PlayerStats> entries, int position) {
        boolean hasNext = entries.size() == PAGE_SIZE;
        LeaderboardMenu menu = new LeaderboardMenu(board, page, hasNext);
        Inventory inv = Bukkit.createInventory(menu, SIZE, title(board));
        menu.attach(inv);

        int offset = page * PAGE_SIZE;
        for (int i = 0; i < entries.size() && i < PAGE_SIZE; i++) {
            inv.setItem(i, entryItem(offset + i + 1, entries.get(i)));
        }
        if (page > 0) {
            inv.setItem(SLOT_PREV, button(Material.ARROW, settings.guiPreviousPage));
        }
        for (Map.Entry<Integer, StatBoard> tab : TAB_SLOTS.entrySet()) {
            inv.setItem(tab.getKey(), tabItem(tab.getValue(), tab.getValue() == board));
        }
        inv.setItem(SLOT_POSITION, positionItem(player, position));
        if (hasNext) {
            inv.setItem(SLOT_NEXT, button(Material.ARROW, settings.guiNextPage));
        }

        player.openInventory(inv);
    }

    private String title(@NotNull StatBoard board) {
        String rendered = legacy(settings.guiTitle.replace("%board%", boardLabel(board)));
        return rendered.length() > 32 ? rendered.substring(0, 32) : rendered; // 1.16 title cap
    }

    private ItemStack entryItem(int position, @NotNull PlayerStats stats) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta == null) {
            return head;
        }
        if (stats.uuid() != null) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(stats.uuid()));
        }
        String[] pairs = entryPlaceholders(position, stats);
        meta.setDisplayName(applyMini(settings.guiEntryName, pairs));
        List<String> lore = new ArrayList<>();
        for (String line : settings.guiEntryLore) {
            lore.add(applyMini(line, pairs));
        }
        meta.setLore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private String[] entryPlaceholders(int position, @NotNull PlayerStats stats) {
        Rank rank = settings.rankFor(stats.score());
        return new String[]{
                "%position%", String.valueOf(position),
                "%player%", stats.name() == null ? "?" : stats.name(),
                "%rank%", rank != null ? rank.display() : "",
                "%score%", String.valueOf(stats.score()),
                "%kills%", String.valueOf(stats.kills()),
                "%deaths%", String.valueOf(stats.deaths()),
                "%kdr%", PlayerStats.formatKdr(stats.kills(), stats.deaths()),
                "%streak%", String.valueOf(stats.maxStreak())
        };
    }

    private ItemStack positionItem(@NotNull Player player, int position) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta == null) {
            return head;
        }
        meta.setOwningPlayer(player);
        meta.setDisplayName(applyMini(settings.guiYourPosition,
                "%position%", position >= 1 ? String.valueOf(position) : "-"));
        head.setItemMeta(meta);
        return head;
    }

    private ItemStack tabItem(@NotNull StatBoard board, boolean selected) {
        ItemStack item = new ItemStack(selected ? Material.NAME_TAG : Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            String label = boardLabel(board);
            meta.setDisplayName(applyMini((selected ? "<green>▶ " : "<gray>") + label));
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack button(@NotNull Material material, @NotNull String mini) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(applyMini(mini));
            item.setItemMeta(meta);
        }
        return item;
    }

    private String boardLabel(@NotNull StatBoard board) {
        String key = board.name().toLowerCase();
        return settings.guiBoards.getOrDefault(key, key);
    }

    private static String applyMini(@NotNull String template, @NotNull String... pairs) {
        String raw = template;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            raw = raw.replace(pairs[i], pairs[i + 1]);
        }
        return legacy(raw);
    }

    private static String legacy(@NotNull String mini) {
        return LEGACY.serialize(MM.deserialize(mini));
    }
}
