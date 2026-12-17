package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.photo.storage.PhotoCollections;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.MapMeta;

/** Owner-only editing and explicitly shared read access; every stale menu action rechecks the current state. Server thread only. Internal, not API. */
public final class CollectionsMenu implements Listener {
    private final SnapshotPlugin plugin;
    private final API core;
    /** Internal, not API. */
    public final PhotoCollections data;
    private final Lang lang;
    /** Internal, not API. */
    public CollectionsMenu(SnapshotPlugin plugin, API core, PhotoCollections data, Lang lang) { this.plugin = plugin; this.core = core; this.data = data; this.lang = lang; }
    private boolean allowed(Player p) { return SnapshotPlugin.enabled(plugin, Feature.COLLECTIONS) && p.isOnline() && p.hasPermission("vystormsnapshot.use"); }
    private void result(Player p, PhotoCollections.Result r) { lang.send(p, "collections.result-" + r.name().toLowerCase(Locale.ROOT)); }
    void prompt(Player p, String key, String initial, Consumer<String> response) {
        prompt(p, key, initial, response, () -> list(p, 0));
    }
    void prompt(Player p, String key, String initial, Consumer<String> response, Runnable back) {
        p.closeInventory();
        core.dialogs().prompt(plugin.host, p, lang.ref("collections.title"), lang.ref("collections." + key), initial,
                text -> { if (allowed(p)) response.accept(text); }, back, this::allowed);
    }
    /** The actions {@link #command} understands, in the order they are suggested. Internal, not API. */
    public static final List<String> ACTIONS = List.of("create", "open", "add", "title", "share", "unshare", "delete");
    /** Tab completion for the first word of {@code /snapshot albums}; later words are names or free text. Internal, not API. */
    public static List<String> suggestActions(String prefix) {
        String typed = prefix == null ? "" : prefix;
        if (!typed.isEmpty() && typed.stripTrailing().length() != typed.length()) return List.of();
        String lower = typed.toLowerCase(Locale.ROOT);
        return ACTIONS.stream().filter(a -> a.startsWith(lower)).toList();
    }
    /** Internal, not API. */
    public void command(Player p, String input) {
        if (!allowed(p)) return;
        if (input == null || input.isBlank()) { list(p, 0); return; }
        String[] args = input.strip().split("\\s+", 3);
        if (args[0].equalsIgnoreCase("create") && args.length == 2) { create(p, args[1]); list(p, 0); return; }
        if (args.length < 2) { lang.send(p, "collections.usage"); return; }
        PhotoCollections.Collection c = data.own(p.getUniqueId(), args[1]);
        if (c == null) { result(p, PhotoCollections.Result.MISSING); return; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "open" -> open(p, c.id(), 0);
            case "add" -> addHeld(p, c.id());
            case "title" -> { if (args.length == 3) result(p, data.title(p.getUniqueId(), c.id(), args[2])); else lang.send(p, "collections.usage"); }
            case "share", "unshare" -> {
                if (args.length != 3) { lang.send(p, "collections.usage"); return; }
                var target = core.compat().platform().getOfflinePlayerIfCached(args[2]);
                if (target == null) { lang.send(p, "unknown-player"); return; }
                result(p, data.share(p.getUniqueId(), c.id(), target.getUniqueId(), args[0].equalsIgnoreCase("share")));
            }
            case "delete" -> confirmDelete(p, c.id(), 0);
            default -> lang.send(p, "collections.usage");
        }
    }
    /** Internal, not API. */
    public void list(Player p, int page) {
        if (plugin.openPanel(p, "collections", page, null, null, null, null, false)) return;
        listChest(p, page);
    }
    void listChest(Player p, int page) {
        if (!allowed(p)) return;
        List<PhotoCollections.Collection> visible = data.visible(p.getUniqueId());
        int at = Math.clamp(page, 0, Math.max(0, (visible.size() - 1) / 45));
        Holder h = holder(p, lang.component(p, "collections.title"));
        for (int i = at * 45; i < Math.min(visible.size(), (at + 1) * 45); i++) {
            var c = visible.get(i);
            Component summary = lang.component(p, "collections.summary", "count", c.photos().size(), "name", c.name());
            ItemStack icon = c.owner().equals(p.getUniqueId()) ? item(Material.BOOK, Component.text(c.title()), summary)
                    : item(Material.BOOK, Component.text(c.title()), summary, lang.component(p, "shared-by", "player",
                            Optional.ofNullable(Bukkit.getOfflinePlayer(c.owner()).getName()).orElse(c.owner().toString())));
            h.set(i % 45, icon, who -> open(who, c.id(), 0));
        }
        h.set(49, item(p, Material.WRITABLE_BOOK, "create"), who -> prompt(who, "name-prompt", "", text -> { create(who, text); list(who, at); }, () -> list(who, at)));
        if (at > 0) h.set(45, item(p, Material.ARROW, "previous"), who -> list(who, at - 1));
        if ((at + 1) * 45 < visible.size()) h.set(53, item(p, Material.ARROW, "next"), who -> list(who, at + 1));
        p.openInventory(h.inventory);
    }
    void open(Player p, UUID id, int page) {
        if (plugin.openPanel(p, "collection", page, null, null, id, null, false)) return;
        openChest(p, id, page);
    }
    void openChest(Player p, UUID id, int page) {
        if (!allowed(p)) return;
        var c = data.get(id);
        if (c == null || !c.visible(p.getUniqueId())) { result(p, PhotoCollections.Result.DENIED); p.closeInventory(); return; }
        int at = Math.clamp(page, 0, Math.max(0, (c.photos().size() - 1) / 45));
        Holder h = holder(p, Component.text(c.title())); h.collection = id; h.page = at;
        for (int i = at * 45; i < Math.min(c.photos().size(), (at + 1) * 45); i++) {
            int map = c.photos().get(i); var entry = plugin.albumEntry(map); var view = Bukkit.getMap(map);
            if (entry == null || !entry.photographer().equals(c.owner()) || view == null) continue;
            ItemStack icon = AlbumChest.icon(core.compat().platform(), view, entry, lang, p);
            core.compat().platform().editMeta(icon, meta -> {
                List<Component> lore = new ArrayList<>(Optional.ofNullable(core.compat().platform().lore(meta)).orElse(List.of()));
                lore.add(lang.component(p, c.owner().equals(p.getUniqueId()) ? "collections.photo-owner" : "collections.photo-reader"));
                core.compat().platform().lore(meta, lore);
            });
            int slot = i % 45; h.maps.put(slot, map); h.inventory.setItem(slot, icon);
        }
        h.set(48, item(p, Material.BOOK, "back"), who -> list(who, 0));
        if (c.owner().equals(p.getUniqueId())) {
            h.set(46, item(p, Material.PAPER, "add-held"), who -> { addHeld(who, id); open(who, id, at); });
            h.set(49, item(p, Material.NAME_TAG, "rename"), who -> prompt(who, "title-prompt", c.title(), text -> { result(who, data.title(who.getUniqueId(), id, text)); open(who, id, at); }, () -> open(who, id, at)));
            h.set(50, item(p, Material.PLAYER_HEAD, "sharing"), who -> sharing(who, id));
            h.set(51, item(p, Material.BARRIER, "delete"), who -> confirmDelete(who, id, at));
            h.set(47, item(Material.MAP, lang.component(p, "select-photos")), who -> select(who, id, 0, at, new LinkedHashSet<>()));
        }
        if (at > 0) h.set(45, item(p, Material.ARROW, "previous"), who -> open(who, id, at - 1));
        if ((at + 1) * 45 < c.photos().size()) h.set(53, item(p, Material.ARROW, "next"), who -> open(who, id, at + 1));
        p.openInventory(h.inventory);
    }
    void sharing(Player p, UUID id) {
        if (plugin.openPanel(p, "sharing", 0, null, null, id, null, false)) return;
        sharingChest(p, id);
    }
    void sharingChest(Player p, UUID id) {
        var c = data.get(id);
        if (!allowed(p) || c == null || !c.owner().equals(p.getUniqueId())) return;
        Holder h = holder(p, lang.component(p, "collections.sharing")); int slot = 0;
        for (UUID reader : c.readers().stream().sorted().toList()) {
            String name = Optional.ofNullable(Bukkit.getOfflinePlayer(reader).getName()).orElse(reader.toString());
            h.set(slot++, item(Material.PLAYER_HEAD, Component.text(name), lang.component(p, "collections.revoke")), who -> {
                result(who, data.share(who.getUniqueId(), id, reader, false)); sharing(who, id);
            });
        }
        h.set(49, item(p, Material.EMERALD, "share"), who -> prompt(who, "player-prompt", "", name -> {
            if (name == null) return;
            var target = core.compat().platform().getOfflinePlayerIfCached(name.strip());
            if (target == null) lang.send(who, "unknown-player");
            else result(who, data.share(who.getUniqueId(), id, target.getUniqueId(), true));
            sharing(who, id);
        }));
        h.set(45, item(p, Material.ARROW, "back"), who -> open(who, id, 0));
        p.openInventory(h.inventory);
    }
    private void confirmDelete(Player p, UUID id, int page) {
        p.closeInventory();
        core.dialogs().confirm(plugin.host, p, lang.ref("collections.delete"), lang.ref("collections.delete-confirm"),
                () -> { if (allowed(p)) { result(p, data.delete(p.getUniqueId(), id)); list(p, 0); } }, () -> open(p, id, page), this::allowed);
    }
    void create(Player p, String name) {
        var change = data.create(p.getUniqueId(), name);
        if (change == PhotoCollections.Result.INVALID) lang.send(p, "name-error");
        else result(p, change);
    }

    void select(Player p, UUID id, int page, int origin, Set<Integer> selected) {
        var c = data.get(id);
        if (!allowed(p) || c == null || !c.owner().equals(p.getUniqueId())) return;
        var photos = plugin.ownShots(p);
        Holder h = holder(p, lang.component(p, "select-photos"));
        int at = Math.clamp(page, 0, Math.max(0, (photos.size() - 1) / 45));
        for (int i = at * 45; i < Math.min(photos.size(), (at + 1) * 45); i++) {
            var photo = photos.get(i);
            int map = photo.map();
            String mark = selected.contains(map) || c.photos().contains(map) ? "✓ " : "";
            h.set(i % 45, item(Material.FILLED_MAP, Component.text(mark + "#" + map + " " + photo.caption())), who -> {
                if (!selected.remove(map) && !c.photos().contains(map)) selected.add(map);
                select(who, id, at, origin, selected);
            });
        }
        h.set(48, item(p, Material.ARROW, "back"), who -> open(who, id, origin));
        h.set(49, item(Material.EMERALD, lang.component(p, "save-selection", "count", selected.size())), who -> {
            if (selected.stream().allMatch(map -> plugin.albumEntry(map) != null && plugin.albumEntry(map).photographer().equals(who.getUniqueId())))
                result(who, data.addPhotos(who.getUniqueId(), id, selected));
            open(who, id, origin);
        });
        if (at > 0) h.set(45, item(p, Material.ARROW, "previous"), who -> select(who, id, at - 1, origin, selected));
        if ((at + 1) * 45 < photos.size()) h.set(53, item(p, Material.ARROW, "next"), who -> select(who, id, at + 1, origin, selected));
        p.openInventory(h.inventory);
    }

    void addHeld(Player p, UUID id) { addHeld(p, id, p.getInventory().getItemInMainHand()); }
    /** Adds the given photo; a Core screen passes the item of the slot it was opened with (it hides the hand). */
    void addHeld(Player p, UUID id, ItemStack held) {
        if (held == null || !(held.getItemMeta() instanceof MapMeta map) || !map.hasMapView() || map.getMapView() == null) { result(p, PhotoCollections.Result.INVALID); return; }
        int first = plugin.photoSet(map.getMapView().getId()).getFirst(); var photo = plugin.albumEntry(first);
        if (photo == null) { result(p, PhotoCollections.Result.MISSING); return; }
        result(p, data.photo(p.getUniqueId(), id, first, photo.photographer(), true));
    }
    private ItemStack item(Player p, Material material, String key) { return item(material, lang.component(p, "collections." + key)); }
    private ItemStack item(Material material, Component title, Component... lore) {
        var platform = core.compat().platform();
        ItemStack item = new ItemStack(material);
        platform.editMeta(item, meta -> { platform.displayName(meta, title.decoration(TextDecoration.ITALIC, false)); platform.lore(meta, Arrays.asList(lore)); });
        return item;
    }
    private Holder holder(Player p, Component title) {
        Holder h = new Holder(p.getUniqueId()); h.inventory = core.compat().platform().createInventory(h, 54, title); return h;
    }
    @EventHandler public void click(InventoryClickEvent event) {
        if (!(core.compat().inventory().top(event.getView()).getHolder() instanceof Holder h)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player p) || !allowed(p) || !h.viewer.equals(p.getUniqueId())
                || event.getClickedInventory() != h.inventory) return;
        int slot = event.getSlot(); Integer map = h.maps.get(slot);
        if (map != null) {
            var c = data.get(h.collection); var photo = plugin.albumEntry(map);
            if (c == null || !c.visible(p.getUniqueId()) || !c.photos().contains(map) || photo == null || !photo.photographer().equals(c.owner())) {
                result(p, PhotoCollections.Result.DENIED); p.closeInventory(); return;
            }
            if (event.isShiftClick() && c.owner().equals(p.getUniqueId())) {
                result(p, data.photo(p.getUniqueId(), c.id(), map, photo.photographer(), false)); open(p, c.id(), h.page);
            } else plugin.reprint(p, map, true);
        } else { Consumer<Player> action = h.actions.get(slot); if (action != null && event.getClick() == org.bukkit.event.inventory.ClickType.LEFT) action.accept(p); }
    }
    /** Keeps this inventory’s click targets with its contents. Server thread only. */
    @EventHandler public void drag(InventoryDragEvent event) { if (core.compat().inventory().top(event.getView()).getHolder() instanceof Holder) event.setCancelled(true); }
    private static final class Holder implements InventoryHolder {
        final UUID viewer; final Map<Integer, Consumer<Player>> actions = new HashMap<>(); final Map<Integer, Integer> maps = new HashMap<>();
        Inventory inventory; UUID collection; int page;
        Holder(UUID viewer) { this.viewer = viewer; }
        void set(int slot, ItemStack item, Consumer<Player> action) { inventory.setItem(slot, item); actions.put(slot, action); }
        @Override public Inventory getInventory() { return inventory; }
    }
}
