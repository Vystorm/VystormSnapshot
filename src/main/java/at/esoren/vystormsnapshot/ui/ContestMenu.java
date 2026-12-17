package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.contest.internal.ContestDuration;
import at.esoren.vystormsnapshot.photo.SnapshotThreads;
import at.esoren.vystormsnapshot.photo.storage.PhotoContest;

import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.map.MapView;

/**
 * Chest menus of the photo contest: the entries (click = vote / take the vote back) with an "enter a photo" button,
 * and the picker with the player's own gallery photos (click = enter that one).
 * Server thread only. Internal, not API.
 */
public final class ContestMenu {
    private ContestMenu() {}

    /** Keeps this inventory’s click targets with its contents. Server thread only. Internal, not API. */
    public static final class Holder implements InventoryHolder {
        final boolean picker;
        /** Internal, not API. */
        public final List<Integer> maps = new ArrayList<>();
        Inventory inventory;
        /** Internal, not API. */
        public final int page;
        final int pages;
        /** Internal, not API. */
        public Holder(boolean picker, int requested, int count) {
            this.picker = picker;
            pages = AlbumChest.pages(count);
            page = Math.clamp(requested, 0, pages - 1);
        }

        /** Internal, not API. */
        public <T> List<T> slice(List<T> all) {
            int from = page * AlbumChest.PAGE_SIZE;
            return all.subList(from, Math.min(from + AlbumChest.PAGE_SIZE, all.size()));
        }

        void arrows(PlatformCompatInterface platform, Lang lang, Player viewer) {
            if (page > 0) inventory.setItem(45, AlbumChest.arrow(platform, lang.component(viewer, "album-previous", "page", page)));
            if (page + 1 < pages) inventory.setItem(53, AlbumChest.arrow(platform, lang.component(viewer, "album-next", "page", page + 2)));
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    /** Internal, not API. */
    public static Inventory entries(PlatformCompatInterface platform, SnapshotPlugin plugin, Lang lang, Player viewer, PhotoContest contest, int page) {
        var ranking = contest.ranking();
        Holder holder = new Holder(false, page, ranking.size());
        long now = System.currentTimeMillis();
        long minutes = Math.max(0, (contest.ends() - now + 59_999) / 60_000);
        Inventory inventory = platform.createInventory(holder, 54,
                lang.component(viewer, "contest.title", "theme", contest.theme(), "time", ContestDuration.format(minutes)));
        holder.inventory = inventory;
        for (PhotoContest.Entry entry : holder.slice(ranking)) {
            MapView view = Bukkit.getMap(entry.map);
            if (view == null) continue;
            ItemStack icon = AlbumChest.icon(platform, view, plugin.albumEntry(entry.map), lang, viewer);
            boolean voted = entry.votes.contains(viewer.getUniqueId()), own = entry.photographer.equals(viewer.getUniqueId());
            platform.editMeta(icon, meta -> {
                List<Component> lore = platform.lore(meta) == null ? new ArrayList<>() : new ArrayList<>(platform.lore(meta));
                lore.add(lang.component(viewer, "contest.entry-by", "player", entry.name, "votes", entry.votes.size()));
                lore.add(lang.component(viewer, own ? "contest.entry-own" : voted ? "contest.entry-unvote" : "contest.entry-vote"));
                platform.lore(meta, lore.stream().map(l -> l.decoration(TextDecoration.ITALIC, false)).toList());
            });
            inventory.setItem(holder.maps.size(), icon);
            holder.maps.add(entry.map);
        }
        ItemStack enter = new ItemStack(Material.WRITABLE_BOOK);
        platform.editMeta(enter, meta -> {
            platform.displayName(meta, lang.component(viewer, "contest.enter-button").decoration(TextDecoration.ITALIC, false));
            platform.lore(meta, List.of(lang.component(viewer, "contest.enter-hint").decoration(TextDecoration.ITALIC, false)));
        });
        inventory.setItem(49, enter);
        holder.arrows(platform, lang, viewer);
        return inventory;
    }

    /** Internal, not API. */
    public static Inventory picker(PlatformCompatInterface platform, SnapshotPlugin plugin, Lang lang, Player viewer, List<Integer> ownExhibits, int page) {
        Holder holder = new Holder(true, page, ownExhibits.size());
        Inventory inventory = platform.createInventory(holder, 54, lang.component(viewer, "contest.picker-title"));
        holder.inventory = inventory;
        for (int map : holder.slice(ownExhibits)) {
            MapView view = Bukkit.getMap(map);
            if (view == null) continue;
            inventory.setItem(holder.maps.size(), AlbumChest.icon(platform, view, plugin.albumEntry(map), lang, viewer));
            holder.maps.add(map);
        }
        inventory.setItem(49, AlbumChest.arrow(platform, lang.component(viewer, "contest.back")));
        holder.arrows(platform, lang, viewer);
        return inventory;
    }

    /** Handles clicks and drags in this menu. Server thread only. Internal, not API. */
    public static final class Clicks implements Listener {
        private final SnapshotPlugin plugin;
        private final InventoryCompatInterface inventories;

        /** Internal, not API. */
        public Clicks(SnapshotPlugin plugin, InventoryCompatInterface inventories) { this.plugin = plugin; this.inventories = inventories; }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            // a menu made by this plugin: menuHolder skips block containers without copying their block state
            if (!(inventories.menuHolder(inventories.top(event.getView())) instanceof Holder holder)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != inventories.top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
            if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT) return;
            int slot = event.getSlot();
            SnapshotThreads.nextTick(plugin, player, () -> activate(player, holder, slot));
        }

        /** Internal, not API. */
        public void activate(Player player, Holder holder, int slot) {
            if (!plugin.activeContest()) { plugin.openContest(player); return; }
            if (slot >= 0 && slot < holder.maps.size()) {
                if (holder.picker) plugin.contestEnter(player, holder.maps.get(slot));
                else {
                    plugin.contestVote(player, holder.maps.get(slot));
                    plugin.openContestChest(player, holder.page);
                }
            } else if ((slot == 45 && holder.page > 0) || (slot == 53 && holder.page + 1 < holder.pages)) {
                int page = holder.page + (slot == 45 ? -1 : 1);
                if (holder.picker) plugin.openContestPickerChest(player, page);
                else plugin.openContestChest(player, page);
            } else if (slot == 49) {
                if (holder.picker) plugin.openContest(player);
                else plugin.openContestPicker(player);
            }
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (inventories.menuHolder(inventories.top(event.getView())) instanceof Holder) event.setCancelled(true);
        }
    }
}
