package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.photo.SnapshotThreads;
import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import at.esoren.vystormsnapshot.ui.Album.Entry;

/** The album chest menus: photo icons, the paged album, its footer, the world picker and the tile picker of a big photo. Server thread only. Internal, not API. */
public final class AlbumChest {
    private final Album album;
    private final PlatformCompatInterface platform;

    AlbumChest(Album album, PlatformCompatInterface platform) {
        this.album = album;
        this.platform = platform;
    }

    /** A map item showing the photo with name and lore. Internal, not API. */
    public static ItemStack icon(PlatformCompatInterface platform, MapView view, Entry entry, Lang lang, Player viewer) {
        ItemStack photo = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) photo.getItemMeta();
        meta.setMapView(view);
        platform.displayName(meta, lang.component(viewer, entry == null || entry.part().isEmpty() ? "photo-name" : "photo-name-part", "part", entry == null ? "" : entry.tileLabel())
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        if (entry != null) {
            if (!entry.caption().isEmpty()) lore.add(lang.component(viewer, "photo-caption")
                    .append(Component.text(entry.caption())).decoration(TextDecoration.ITALIC, false));
            lore.add(lang.component(viewer, "photo-lore", "player", entry.name(), "world", entry.world(), "date", entry.date()).decoration(TextDecoration.ITALIC, false));
            if (viewer != null && (entry.sharedLocation() || entry.photographer().equals(viewer.getUniqueId())) && !entry.where().isEmpty()) lore.add(lang.component(viewer, "photo-where", "where", entry.where()).decoration(TextDecoration.ITALIC, false));
        }
        platform.lore(meta, lore);
        photo.setItemMeta(meta);
        return photo;
    }

    static final int PAGE_SIZE = 45;

    static int pages(int count) { return Math.max(1, (count + PAGE_SIZE - 1) / PAGE_SIZE); }

    /** {@code gallery}: null while the gallery is switched off, otherwise each photo shows whether it is on show. */
    Inventory menu(Lang lang, Player player, int page, Gallery gallery, String world) {
        return menu(lang, player, page, gallery, world, null);
    }

    Inventory menu(Lang lang, Player player, int page, Gallery gallery, String world, String query) {
        return menu(lang, player, page, gallery, world, query, false, false);
    }

    /**
     * {@code postcards}: the player may send postcards (Q on a photo); {@code captions}: captions are on (Ctrl+Q edits
     * the caption). Both 1.22.0; off, the photo lore is as before.
     */
    Inventory menu(Lang lang, Player player, int page, Gallery gallery, String world, String query, boolean postcards, boolean captions) {
        return menu(lang, player, page, gallery, world, query, postcards, captions, n -> Component.empty());
    }

    Inventory menu(Lang lang, Player player, int page, Gallery gallery, String world, String query, boolean postcards, boolean captions,
                   java.util.function.IntFunction<Component> price) {
        Holder holder = new Holder();
        holder.platform = platform;
        holder.world = world;
        holder.query = query;
        List<Entry> mine = album.shots(player.getUniqueId(), world, query);
        int pages = pages(mine.size()), perPage = PAGE_SIZE;
        holder.page = Math.clamp(page, 0, pages - 1);
        int size = 54;
        Component title = query != null
                ? lang.component(player, "album-title-search", "count", Integer.toString(mine.size()),
                        "page", Integer.toString(holder.page + 1), "pages", Integer.toString(pages))
                : world != null
                ? lang.component(player, "album-title-world", "world", world, "count", Integer.toString(mine.size()),
                        "page", Integer.toString(holder.page + 1), "pages", Integer.toString(pages))
                : pages > 1
                ? lang.component(player, "album-title-page", "count", Integer.toString(mine.size()), "page", Integer.toString(holder.page + 1), "pages", Integer.toString(pages))
                : lang.component(player, "album-title", "count", Integer.toString(mine.size()));
        Inventory inventory = platform.createInventory(holder, size, title);
        holder.inventory = inventory;
        for (Entry entry : mine.subList(holder.page * perPage, Math.min(mine.size(), (holder.page + 1) * perPage))) {
            MapView view = Bukkit.getMap(entry.map());
            if (view == null) continue;
            ItemStack icon = icon(platform, view, entry, lang, player);
            int maps = Album.set(entry, album::stored).size();
            platform.editMeta(icon, meta -> {
                List<Component> lore = platform.lore(meta) == null ? new ArrayList<>() : new ArrayList<>(platform.lore(meta));
                if (captions) lore.add(lang.component(player, "album-caption-key").decoration(TextDecoration.ITALIC, false));
                lore.add(lang.component(player, "album-reprint").append(Component.space()).append(price.apply(1)).decoration(TextDecoration.ITALIC, false));
                if (postcards) lore.add(lang.component(player, "album-postcard-key").decoration(TextDecoration.ITALIC, false));
                if (maps > 1) lore.add(lang.component(player, "tile-browser"));
                if (maps > 1) lore.add(lang.component(player, "album-reprint-all", "maps", "◊")
                        .replaceText(change -> change.matchLiteral("◊").replacement(price.apply(maps))).decoration(TextDecoration.ITALIC, false));
                if (gallery != null) {
                    Gallery.Exhibit exhibit = gallery.exhibit(album.set(entry.map()).getFirst());
                    lore.add((exhibit == null ? lang.component(player, "album-publish")
                            : lang.component(player, "album-published", "likes", Integer.toString(exhibit.likes.size()))).decoration(TextDecoration.ITALIC, false));
                }
                platform.lore(meta, lore);
            });
            inventory.setItem(holder.maps.size(), icon);
            holder.maps.add(entry.map());
        }
        if (pages > 1) {
            if (holder.page > 0) inventory.setItem(45, arrow(platform, lang.component(player, "album-previous", "page", Integer.toString(holder.page))));
            if (holder.page < pages - 1) inventory.setItem(53, arrow(platform, lang.component(player, "album-next", "page", Integer.toString(holder.page + 2))));
        }
        return inventory;
    }

    void footer(Inventory inventory, SnapshotPlugin plugin, Lang lang, Player player) {
        Holder holder = (Holder) inventory.getHolder();
        Runnable back = () -> holder.reopen(plugin, player, holder.page);
        holder.button(46, Material.COMPASS, lang.component(player, "qol.community"), () -> plugin.community(player));
        holder.button(47, Material.GRASS_BLOCK, lang.component(player, "panel.world"),
                () -> plugin.pickAlbumWorld(player, holder.query, back));
        if (SnapshotPlugin.enabled(plugin, Feature.SEARCH)) holder.button(48, Material.SPYGLASS, lang.component(player, "panel.search"),
                () -> plugin.searchAlbum(player, holder.world, holder.query, back));
        if (holder.world != null || holder.query != null) holder.button(49, Material.MILK_BUCKET, lang.component(player, "qol.clear"),
                () -> plugin.openAlbum(player, 0));
        if (plugin.postcardsOn(player)) holder.button(50, Material.PAPER, lang.component(player, "qol.collect", "count", plugin.waitingPostcards(player)), () -> {
            if (plugin.postcardsOn(player)) plugin.collectPostcards(player, true);
            back.run();
        });
        if (plugin.activeContest()) holder.button(51, Material.GOLD_INGOT, Component.text(plugin.contestTitle(player)), () -> plugin.openContest(player));
    }

    void worldPicker(SnapshotPlugin plugin, Lang lang, Player player, String query, Runnable back, int requested) {
        List<String> worlds = album.worlds(player.getUniqueId());
        int page = Math.clamp(requested, 0, pages(worlds.size()) - 1);
        Holder holder = new Holder();
        holder.platform = platform;
        holder.inventory = platform.createInventory(holder, 54, lang.component(player, "panel.world"));
        for (int i = page * PAGE_SIZE; i < Math.min(worlds.size(), (page + 1) * PAGE_SIZE); i++) {
            String name = worlds.get(i);
            holder.button(i % PAGE_SIZE, Material.GRASS_BLOCK, Component.text(name), () -> plugin.openAlbum(player, 0, name, query));
        }
        if (page > 0) holder.button(45, Material.ARROW, lang.component(player, "collections.previous"),
                () -> worldPicker(plugin, lang, player, query, back, page - 1));
        holder.button(49, Material.ARROW, lang.component(player, "contest.back"), back);
        if (page + 1 < pages(worlds.size())) holder.button(53, Material.ARROW, lang.component(player, "collections.next"),
                () -> worldPicker(plugin, lang, player, query, back, page + 1));
        player.openInventory(holder.inventory);
    }

    static ItemStack arrow(PlatformCompatInterface platform, Component name) {
        ItemStack arrow = new ItemStack(Material.ARROW);
        platform.editMeta(arrow, meta -> platform.displayName(meta, name.decoration(TextDecoration.ITALIC, false)));
        return arrow;
    }

    void tiles(SnapshotPlugin plugin, Lang lang, Player player, int map, int page, Runnable back) {
        Entry photo = album.entry(map);
        if (photo == null || !photo.photographer().equals(player.getUniqueId())) return;
        List<Integer> ids = album.set(map);
        Holder h = new Holder();
        h.tilePicker = true;
        h.platform = platform;
        h.inventory = platform.createInventory(h, 54, lang.component(player, "photo-name"));
        for (int i = page * PAGE_SIZE; i < Math.min(ids.size(), (page + 1) * PAGE_SIZE); i++) {
            int id = ids.get(i);
            MapView view = Bukkit.getMap(id);
            if (view == null) continue;
            h.inventory.setItem(i % PAGE_SIZE, icon(platform, view, album.entry(id), lang, player));
            h.actions.put(i % PAGE_SIZE, () -> plugin.reprint(player, id, false));
        }
        h.button(49, Material.ARROW, lang.component(player, "collections.back"), back);
        if (page > 0) h.button(45, Material.ARROW, lang.component(player, "collections.previous"), () -> tiles(plugin, lang, player, map, page - 1, back));
        if ((page + 1) * PAGE_SIZE < ids.size()) h.button(53, Material.ARROW, lang.component(player, "collections.next"), () -> tiles(plugin, lang, player, map, page + 1, back));
        player.openInventory(h.inventory);
    }

    /** Keeps this inventory’s click targets with its contents. Server thread only. */
    private static final class Holder implements InventoryHolder {
        private boolean tilePicker;
        private final List<Integer> maps = new ArrayList<>();
        private Inventory inventory;
        private int page;
        PlatformCompatInterface platform;
        final Map<Integer, Runnable> actions = new HashMap<>();
        void button(int slot, Material material, Component label, Runnable action) {
            ItemStack item = new ItemStack(material);
            platform.editMeta(item, meta -> platform.displayName(meta, label.decoration(TextDecoration.ITALIC, false)));
            inventory.setItem(slot, item);
            actions.put(slot, action);
        }

        private String world;
        private String query;

        void reopen(SnapshotPlugin plugin, Player player, int page) {
            if (query == null) plugin.openAlbum(player, page, world);
            else plugin.openAlbum(player, page, world, query);
        }

        @Override public Inventory getInventory() { return inventory; }
    }

    /** Handles clicks and drags in this menu. Server thread only. Internal, not API. */
    public static final class Clicks implements Listener {
        private final SnapshotPlugin plugin;

        private final InventoryCompatInterface inventories;

        /** Internal, not API. */
        public Clicks(SnapshotPlugin plugin, InventoryCompatInterface inventories) { this.plugin = plugin; this.inventories = inventories; }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(inventories.top(event.getView()).getHolder() instanceof Holder holder)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != inventories.top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
            int slot = event.getSlot();
            Runnable action = holder.actions.get(slot);
            if (action != null) {
                if (holder.tilePicker && event.getClick() != org.bukkit.event.inventory.ClickType.LEFT) return;
                SnapshotThreads.nextTick(plugin, player, action);
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.SHIFT_RIGHT) {
                int map = holder.maps.get(slot);
                SnapshotThreads.nextTick(plugin, player, () -> plugin.tiles(player, map, 0, () -> holder.reopen(plugin, player, holder.page)));
                return;
            }
            // 1.22.0: Q sends the photo as a postcard, Ctrl+Q edits its caption (each only while it is offered), one tick later
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.DROP && plugin.postcardsOn(player)) {
                int map = holder.maps.get(slot), page = holder.page;
                SnapshotThreads.nextTick(plugin, player, () -> plugin.postcardFromChest(player, map, () -> holder.reopen(plugin, player, page)));
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.CONTROL_DROP && plugin.captionsOn()) {
                int map = holder.maps.get(slot), page = holder.page;
                SnapshotThreads.nextTick(plugin, player, () -> plugin.captionFromChest(player, map, () -> holder.reopen(plugin, player, page)));
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.RIGHT && plugin.galleryOn(player)) {
                SnapshotThreads.nextTick(plugin, player, () -> plugin.chestPublish(player, holder.maps.get(slot),
                        () -> holder.reopen(plugin, player, holder.page)));
            }
            else if (slot >= 0 && slot < holder.maps.size() && (event.getClick() == org.bukkit.event.inventory.ClickType.LEFT || event.getClick() == org.bukkit.event.inventory.ClickType.SHIFT_LEFT)) plugin.reprint(player, holder.maps.get(slot), event.isShiftClick());
            else if (slot == 45 && event.getCurrentItem() != null) holder.reopen(plugin, player, holder.page - 1);
            else if (slot == 53 && event.getCurrentItem() != null) holder.reopen(plugin, player, holder.page + 1);
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (inventories.top(event.getView()).getHolder() instanceof Holder) event.setCancelled(true);
        }
    }
}
