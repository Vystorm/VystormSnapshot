package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.photo.SnapshotThreads;

import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/** Opens album, gallery and preview screens. Server thread only. Internal, not API. */
public final class AlbumMenu {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public AlbumMenu(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public void openAlbum(Player player, int page) {
        if (plugin.on(Feature.ALBUM)) plugin.collectPrints(player);
        openAlbum(player, page, null);
    }

    /** Internal, not API. */
    public void openAlbum(Player player, int page, String world) {
        openAlbum(player, page, world, null);
    }

    /** Internal, not API. */
    public void openAlbum(Player player, int page, String world, String query) {
        if (query != null ? plugin.off(player, Feature.SEARCH) || plugin.needs(player, Feature.ALBUM) : plugin.off(player, Feature.ALBUM)) return;
        // 1.28.0: the album as an HTML screen with the real pictures (Core 0.90.0); a world filter keeps the menu
        if (world == null && SnapshotPlugin.enabled(plugin, Feature.HTML_ALBUM) && AlbumHtml.available()) {
            if (html == null) html = new AlbumHtml(plugin);
            if (html.open(player, page, query, p -> openAlbumMenu(p, page, null, query))) return;
        }
        openAlbumMenu(player, page, world, query);
    }

    private AlbumHtml html;

    /** The album menu (Core screen panel, else chest), as before 1.28.0. */
    void openAlbumMenu(Player player, int page, String world, String query) {
        if (plugin.openPanel(player, "album", page, world, query, null, null, false)) return;
        plugin.openAlbumChest(player, page, world, query);
    }

    /** Internal, not API. */
    public List<Album.Entry> ownShots(Player player) { return plugin.album().shots(player.getUniqueId(), null, null); }

    /** Internal, not API. */
    public void preview(Player player, int map, java.util.function.Predicate<Player> access, Runnable back) {
        if (!access.test(player)) return;
        var photo = plugin.album().entry(map);
        List<Integer> ids = plugin.album().set(map);
        int across = photo != null && photo.width() > 0 && ids.size() % photo.width() == 0 ? photo.width() : ids.size();
        if (!plugin.skins().background(() -> {
            try {
                var image = plugin.store().preview(ids, across);
                var body = Component.text();
                for (int y = 0; y < image.length; y++) {
                    if (y > 0) body.append(Component.newline());
                    for (int rgb : image[y]) body.append(Component.text("█", net.kyori.adventure.text.format.TextColor.color(rgb)));
                }
                SnapshotThreads.nextTick(plugin, player, () -> {
                    if (!player.isOnline() || !access.test(player)) return;
                    var button = new DialogButton(plugin.language().component(player, "collections.back"), (who, response) -> back.run());
                    plugin.core().dialogs().open(plugin.host, player, new DialogRequest(plugin.language().component(player, "photo-name"),
                            List.of(Vystorm.vystorm_core.compat.dialog.DialogBody.plainMessage(body.build(), 400)),
                            List.of(), List.of(button), access, back));
                });
            } catch (IOException failure) {
                SnapshotThreads.nextTick(plugin, player, () -> { if (player.isOnline()) plugin.language().send(player, "missing-tile", "map", map); });
            }
        })) plugin.language().send(player, "busy");
    }

    /** Internal, not API. */
    public void tiles(Player player, int map, int page, Runnable back) { plugin.album().chest().tiles(plugin, plugin.language(), player, map, page, back); }

    /** Internal, not API. */
    public void openAlbumChest(Player player, int page, String world, String query) {
        var inventory = plugin.album().chest().menu(plugin.language(), player, page, galleryOn(player) ? plugin.gallery() : null, world, query, plugin.postcardsOn(player), plugin.captionsOn(), n -> plugin.price(player, n));
        plugin.album().chest().footer(inventory, plugin, plugin.language(), player);
        player.openInventory(inventory);
    }

    /** Internal, not API. */
    public void openHub(Player player) {
        try { plugin.core().gui().hub().open(player, null); }
        catch (LinkageError olderCore) { community(player); }
    }

    /** Internal, not API. */
    public void community(Player player) {
        plugin.core().gui().openDirectory(player, 0, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.COMMUNITY.group());
    }

    /** Internal, not API. */
    public void pickAlbumWorld(Player player, String query, Runnable back) {
        if (!plugin.off(player, Feature.ALBUM)) plugin.album().chest().worldPicker(plugin, plugin.language(), player, query, back, 0);
    }

    /** Internal, not API. */
    public void searchAlbum(Player player, String world, String query, Runnable back) {
        if (!plugin.off(player, Feature.SEARCH)) plugin.prompt(player, "panel.search", query, "/snapshot search TEXT",
                text -> openAlbum(player, 0, world, text.isBlank() ? null : text.strip()), back);
    }

    /** Internal, not API. */
    public List<String> albumWorlds(Player player) { return plugin.album().worlds(player.getUniqueId()); }

    // --- gallery ---

    /** Internal, not API. */
    public boolean galleryOn(Player player) { return plugin.galleryEnabled() && plugin.gallery().broken() == null && player.hasPermission("vystormsnapshot.gallery"); }

    /** Internal, not API. */
    public boolean galleryPrints() { return plugin.settings.galleryPrints(); }

    /** Internal, not API. */
    public Album.Entry albumEntry(int map) { return plugin.album().entry(map); }

    /** Internal, not API. */
    public List<Integer> photoSet(int map) { return plugin.album().set(map); }

    /** Internal, not API. */
    public void openGallery(Player player, int page, boolean top, UUID onlyBy, String onlyName) {
        if (plugin.openPanel(player, "gallery", page, null, null, onlyBy, onlyName, top)) return;
        openGalleryChest(player, page, top, onlyBy, onlyName);
    }

    /** Internal, not API. */
    public void openGalleryChest(Player player, int page, boolean top, UUID onlyBy, String onlyName) {
        if (plugin.galleryEnabled() && plugin.gallery().broken() != null && player.hasPermission("vystormsnapshot.gallery")) {
            plugin.language().send(player, player.hasPermission("vystormsnapshot.gallery.moderate") ? "gallery-broken-admin" : "gallery-broken", "file", plugin.gallery().broken());
            return;
        }
        if (!plugin.galleryEnabled()) { plugin.language().send(player, "feature-off"); return; }
        if (!galleryOn(player)) { plugin.language().send(player, "denied"); return; }
        player.openInventory(plugin.gallery().menu(plugin, plugin.language(), player, page, top, onlyBy, onlyName));
    }

    /** {@code /snapshot gallery [player]}: everyone's photos, or one photographer's. Internal, not API. */
    public void gallery(Player player, String name) {
        if (plugin.off(player, Feature.GALLERY)) return;
        if (name == null) { openGallery(player, 0, plugin.preference(player, "gallery-top", false), null, null); return; }
        var target = plugin.core().compat().platform().getOfflinePlayerIfCached(name);
        if (target == null) { plugin.language().send(player, "unknown-player"); return; }
        openGallery(player, 0, plugin.preference(player, "gallery-top", false), target.getUniqueId(), target.getName() == null ? name : target.getName());
    }
}
