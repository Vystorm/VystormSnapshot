package at.esoren.vystormsnapshot;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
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

/** Who took which photo (photos/album.yml) and the album menu to look at and reprint your own photos. */
final class Album {
    record Entry(int map, UUID photographer, String name, String world, String where, String date, String part, String caption, int width, boolean sharedLocation) {
        Entry(int map, UUID photographer, String name, String world, String where, String date, String part, String caption) {
            this(map, photographer, name, world, where, date, part, caption, 0, false);
        }
        Entry(int map, UUID photographer, String name, String world, String where, String date, String part) {
            this(map, photographer, name, world, where, date, part, "");
        }
        Entry caption(String text) { return new Entry(map, photographer, name, world, where, date, part, text, width, sharedLocation); }
        Entry location(boolean shared) { return new Entry(map, photographer, name, world, where, date, part, caption, width, shared); }

        String tileLabel() {
            if (width <= 0 || part.isEmpty()) return part;
            int[] tile = tileNumbers();
            if (tile == null) return part;
            int index = tile[0] - 1;
            return part + " · " + width + "×" + (tile[1] / width) + " · ↔ " + (index % width + 1) + " ↕ " + (index / width + 1);
        }

        int[] tileNumbers() {
            String[] parts = part.split("/", -1);
            if (parts.length != 2) return null;
            try {
                int i = Integer.parseInt(parts[0]), n = Integer.parseInt(parts[1]);
                return i >= 1 && i <= n && n <= 64 ? new int[]{i, n} : null;
            } catch (NumberFormatException invalid) { return null; }
        }
    }

    enum Caption { SAVED, MISSING, NOT_OWNER, INVALID, UNAVAILABLE }

    private final Path file;
    private final Logger logger;
    private final AtomicFilesInterface files;
    private final PlatformCompatInterface platform;
    private final Map<Integer, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Object> unreadable = new LinkedHashMap<>();
    /** Name the unreadable album.yml was moved to; while set the album is never saved. */
    private String broken;

    /** @param files {@code api.data().files()}; @param platform {@code api.compat().platform()} */
    Album(Path file, Logger logger, AtomicFilesInterface files, PlatformCompatInterface platform) {
        this.file = file;
        this.logger = logger;
        this.files = files;
        this.platform = platform;
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        YamlConfiguration yaml = new YamlConfiguration();
        try { yaml.load(file.toFile()); }
        catch (IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
            // Never start empty and overwrite the album with the next photo: move the file aside and stop saving.
            String aside = file.getFileName() + ".broken-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            try { Files.move(file, file.resolveSibling(aside)); broken = aside; }
            catch (IOException moveFailed) { broken = file.getFileName().toString(); }
            logger.severe("album.yml could not be read (" + failure.getMessage() + "). It was kept as photos/" + broken
                    + "; new photos are not added to the album until the next restart. Fix that file, rename it back to album.yml and restart.");
            return;
        }
        readRows(yaml);
    }

    synchronized void reloadRepaired() throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        var verified = YamlCheck.repaired(file, "photos");
        entries.clear();
        unreadable.clear();
        broken = null;
        readRows(verified);
    }

    private void readRows(YamlConfiguration yaml) {
        ConfigurationSection photos = yaml.getConfigurationSection("photos");
        if (photos == null && yaml.contains("photos")) {
            broken = file.getFileName().toString();
            logger.severe("album.yml: photos must be a section; the file is unchanged and saving is disabled until restart.");
            return;
        }
        if (photos == null) return;
        for (String key : photos.getKeys(false)) {
            ConfigurationSection c = photos.getConfigurationSection(key);
            try {
                int map = Integer.parseInt(key);
                entries.put(map, new Entry(map, UUID.fromString(c.getString("by")), c.getString("name", "?"), c.getString("world", ""),
                        c.getString("where", ""), c.getString("date", ""), c.getString("part", ""), c.getString("caption", ""), c.getInt("width"), c.getBoolean("shared-location")));
            } catch (RuntimeException invalid) {
                Object raw = photos.get(key);
                unreadable.put(key, raw instanceof ConfigurationSection section ? snapshot(section) : raw);
                logger.warning("album.yml: invalid photo '" + key + "' is unavailable; its original data is preserved.");
            }
        }
    }

    private static Map<String, Object> snapshot(ConfigurationSection section) {
        Map<String, Object> values = new LinkedHashMap<>();
        section.getValues(false).forEach((key, value) -> values.put(key,
                value instanceof ConfigurationSection nested ? snapshot(nested) : value));
        return values;
    }

    synchronized void add(Entry entry) {
        addAll(List.of(entry));
    }

    /** Adds the maps of one photo and writes album.yml once (1.23.0: a 64-map photo wrote it 64 times in one tick). */
    synchronized boolean addAll(List<Entry> added) {
        boolean changed = false;
        for (Entry entry : added) {
            if (unreadable.containsKey(Integer.toString(entry.map()))) {
                logger.warning("album.yml: refusing to replace invalid photo " + entry.map() + "; repair its data first.");
                continue;
            }
            entries.put(entry.map(), entry);
            changed = true;
        }
        return changed && save();
    }

    private boolean save() {
        if (broken != null) return false;
        YamlConfiguration yaml = new YamlConfiguration();
        unreadable.forEach((key, value) -> yaml.set("photos." + key, value));
        for (Entry e : entries.values()) {
            String base = "photos." + e.map();
            yaml.set(base + ".by", e.photographer().toString());
            yaml.set(base + ".name", e.name());
            yaml.set(base + ".world", e.world());
            yaml.set(base + ".where", e.where());
            yaml.set(base + ".date", e.date());
            if (e.width() > 0) yaml.set(base + ".width", e.width());
            if (e.sharedLocation()) yaml.set(base + ".shared-location", true);
            if (!e.part().isEmpty()) yaml.set(base + ".part", e.part());
            if (!e.caption().isEmpty()) yaml.set(base + ".caption", e.caption());
        }
        try { files.write(file, yaml); }
        catch (IOException failure) { logger.warning("Could not save album.yml: " + failure.getMessage()); return false; }
        return true;
    }

    /** Update the whole picture in one atomic write; a failed save leaves the old captions intact. */
    synchronized Caption caption(int map, UUID player, String text, int maxLength) {
        if (broken != null) return Caption.UNAVAILABLE;
        Entry entry = entries.get(map);
        if (entry == null) return Caption.MISSING;
        if (!entry.photographer().equals(player)) return Caption.NOT_OWNER;
        String value = text == null ? "" : text.strip();
        if (value.codePointCount(0, value.length()) > maxLength
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0x00a7
                        || c == 0x2028 || c == 0x2029)) return Caption.INVALID;
        Map<Integer, Entry> before = new LinkedHashMap<>();
        for (int id : set(map)) {
            Entry old = entries.get(id);
            before.put(id, old);
            entries.put(id, old.caption(value));
        }
        if (save()) return Caption.SAVED;
        entries.putAll(before);
        return Caption.UNAVAILABLE;
    }

    boolean showLocation = true;

    synchronized Entry entry(int map) {
        Entry photo = entries.get(map);
        return showLocation || photo == null ? photo : new Entry(photo.map(), photo.photographer(), photo.name(), photo.world(),
                "", photo.date(), photo.part(), photo.caption(), photo.width(), false);
    }

    synchronized boolean shareLocation(UUID owner, int map, boolean share) {
        Entry photo = entries.get(map);
        if (photo == null || !photo.photographer().equals(owner) || broken != null) return false;
        Map<Integer, Entry> before = new LinkedHashMap<>();
        for (int id : set(map)) {
            Entry old = entries.get(id);
            before.put(id, old);
            entries.put(id, old.location(share));
        }
        if (save()) return true;
        entries.putAll(before);
        return false;
    }

    synchronized List<Entry> shots(UUID owner, String world, String query) {
        Map<Integer, Entry> shots = new LinkedHashMap<>();
        for (Entry photo : of(owner, world, query)) {
            int first = set(photo.map()).getFirst();
            shots.putIfAbsent(first, entry(first));
        }
        return List.copyOf(shots.values());
    }

    /** Every photo, oldest first, as a read-only view (server thread; the rankings count it). */
    synchronized java.util.Collection<Entry> all() { return List.copyOf(entries.values()); }

    /** The file name the unreadable album.yml was moved to, or null when the album loaded fine. */
    synchronized String broken() { return broken; }

    /** All maps of the big photo this map belongs to, see {@link #set(Entry, java.util.function.IntFunction)}. */
    synchronized List<Integer> set(int map) {
        Entry entry = entries.get(map);
        return entry == null ? List.of(map) : set(entry, entries::get);
    }

    /** The newest photos of a player first. */
    synchronized List<Entry> of(UUID player) { return of(player, null); }

    synchronized List<Entry> of(UUID player, String world) {
        return of(player, world, null);
    }

    synchronized List<Entry> of(UUID player, String world, String query) {
        String needle = query == null ? "" : query.strip().toLowerCase(java.util.Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry entry : entries.values()) if (entry.photographer().equals(player)
                && (world == null || entry.world().equalsIgnoreCase(world))
                && (needle.isEmpty() || entry.caption().toLowerCase(java.util.Locale.ROOT).contains(needle))) out.add(entry);
        java.util.Collections.reverse(out);
        return out;
    }

    /** Stored worlds, including unloaded ones; only suggest the player's own photo locations. */
    synchronized List<String> worlds(UUID player) {
        return of(player).stream().map(Entry::world).filter(world -> !world.isBlank()).distinct().sorted().toList();
    }

    /** A map item showing the photo with name and lore. */
    static ItemStack icon(PlatformCompatInterface platform, MapView view, Entry entry, Lang lang, Player viewer) {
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

    /**
     * All maps of the big photo {@code clicked} belongs to ("2/6" → the six maps in order), or just {@code clicked}
     * when it is a single photo or a part of the set is missing.
     */
    static List<Integer> set(Entry clicked, java.util.function.IntFunction<Entry> lookup) {
        String[] part = clicked.part().split("/");
        if (part.length != 2) return List.of(clicked.map());
        try {
            int index = Integer.parseInt(part[0]), total = Integer.parseInt(part[1]);
            if (index < 1 || index > total || total > 64) return List.of(clicked.map());
            List<Integer> maps = new ArrayList<>();
            for (int i = 1; i <= total; i++) {
                Entry other = lookup.apply(clicked.map() - index + i);
                if (other == null || !other.photographer().equals(clicked.photographer()) || !other.part().equals(i + "/" + total))
                    return List.of(clicked.map());
                maps.add(other.map());
            }
            return maps;
        } catch (NumberFormatException wrong) {
            return List.of(clicked.map());
        }
    }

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
        List<Entry> mine = shots(player.getUniqueId(), world, query);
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
            int maps = set(entry, entries::get).size();
            platform.editMeta(icon, meta -> {
                List<Component> lore = platform.lore(meta) == null ? new ArrayList<>() : new ArrayList<>(platform.lore(meta));
                if (captions) lore.add(lang.component(player, "album-caption-key").decoration(TextDecoration.ITALIC, false));
                lore.add(lang.component(player, "album-reprint").append(Component.space()).append(price.apply(1)).decoration(TextDecoration.ITALIC, false));
                if (postcards) lore.add(lang.component(player, "album-postcard-key").decoration(TextDecoration.ITALIC, false));
                if (maps > 1) lore.add(lang.component(player, "tile-browser"));
                if (maps > 1) lore.add(lang.component(player, "album-reprint-all", "maps", "◊")
                        .replaceText(change -> change.matchLiteral("◊").replacement(price.apply(maps))).decoration(TextDecoration.ITALIC, false));
                if (gallery != null) {
                    Gallery.Exhibit exhibit = gallery.exhibit(set(entry.map()).getFirst());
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
        List<String> worlds = worlds(player.getUniqueId());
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
        Entry photo = entry(map);
        if (photo == null || !photo.photographer().equals(player.getUniqueId())) return;
        List<Integer> ids = set(map);
        Holder h = new Holder();
        h.tilePicker = true;
        h.platform = platform;
        h.inventory = platform.createInventory(h, 54, lang.component(player, "photo-name"));
        for (int i = page * PAGE_SIZE; i < Math.min(ids.size(), (page + 1) * PAGE_SIZE); i++) {
            int id = ids.get(i);
            MapView view = Bukkit.getMap(id);
            if (view == null) continue;
            h.inventory.setItem(i % PAGE_SIZE, icon(platform, view, entry(id), lang, player));
            h.actions.put(i % PAGE_SIZE, () -> plugin.reprint(player, id, false));
        }
        h.button(49, Material.ARROW, lang.component(player, "collections.back"), back);
        if (page > 0) h.button(45, Material.ARROW, lang.component(player, "collections.previous"), () -> tiles(plugin, lang, player, map, page - 1, back));
        if ((page + 1) * PAGE_SIZE < ids.size()) h.button(53, Material.ARROW, lang.component(player, "collections.next"), () -> tiles(plugin, lang, player, map, page + 1, back));
        player.openInventory(h.inventory);
    }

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

    static final class Clicks implements Listener {
        private final SnapshotPlugin plugin;

        private final InventoryCompatInterface inventories;

        Clicks(SnapshotPlugin plugin, InventoryCompatInterface inventories) { this.plugin = plugin; this.inventories = inventories; }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(inventories.top(event.getView()).getHolder() instanceof Holder holder)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != inventories.top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
            int slot = event.getSlot();
            Runnable action = holder.actions.get(slot);
            if (action != null) {
                if (holder.tilePicker && event.getClick() != org.bukkit.event.inventory.ClickType.LEFT) return;
                SnapshotPlugin.nextTick(plugin, player, action);
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.SHIFT_RIGHT) {
                int map = holder.maps.get(slot);
                SnapshotPlugin.nextTick(plugin, player, () -> plugin.tiles(player, map, 0, () -> holder.reopen(plugin, player, holder.page)));
                return;
            }
            // 1.22.0: Q sends the photo as a postcard, Ctrl+Q edits its caption (each only while it is offered), one tick later
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.DROP && plugin.postcardsOn(player)) {
                int map = holder.maps.get(slot), page = holder.page;
                SnapshotPlugin.nextTick(plugin, player, () -> plugin.postcardFromChest(player, map, () -> holder.reopen(plugin, player, page)));
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.CONTROL_DROP && plugin.captionsOn()) {
                int map = holder.maps.get(slot), page = holder.page;
                SnapshotPlugin.nextTick(plugin, player, () -> plugin.captionFromChest(player, map, () -> holder.reopen(plugin, player, page)));
                return;
            }
            if (slot >= 0 && slot < holder.maps.size() && event.getClick() == org.bukkit.event.inventory.ClickType.RIGHT && plugin.galleryOn(player)) {
                SnapshotPlugin.nextTick(plugin, player, () -> plugin.chestPublish(player, holder.maps.get(slot),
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
