package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.photo.storage.PhotoCollections;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.Gallery;

import java.time.LocalDate;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/** Publishes, withdraws and likes gallery photos. Server thread only. Internal, not API. */
public final class GalleryService {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public GalleryService(SnapshotPlugin plugin) { this.plugin = plugin; }

    final Map<Integer, Integer> pendingLikes = new java.util.concurrent.ConcurrentHashMap<>();

    /** Publish the whole photo, including when a tile other than the first was selected. Internal, not API. */
    public void publish(Player player, int map) {
        int first = plugin.album().set(map).getFirst();
        Album.Entry entry = plugin.album().entry(first);
        if (entry == null || !entry.photographer().equals(player.getUniqueId())) return;
        if (!plugin.galleryOn(player) || plugin.gallery().shown(first)) return;
        if (plugin.gallery().hold(first) != null) { plugin.language().send(player, "gallery-held", "reason", plugin.gallery().hold(first)); return; }
        if (plugin.settings.galleryMax > 0 && plugin.gallery().count(player.getUniqueId()) >= plugin.settings.galleryMax) {
            plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "gallery-full", "max", Integer.toString(plugin.settings.galleryMax)));
            return;
        }
        plugin.gallery().publish(first, player.getUniqueId(), player.getName(), LocalDate.now().toString(), System.currentTimeMillis());
        plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "gallery-published"));
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_FRAME_ADD_ITEM, 0.8f, 1.2f);
    }

    /** Internal, not API. */
    public void chestPublish(Player player, int map, Runnable back) {
        int first = plugin.album().set(map).getFirst();
        if (plugin.gallery().shown(first)) confirmUnpublish(player, first, back);
        else { publish(player, first); back.run(); }
    }

    /** Internal, not API. */
    public void confirmUnpublish(Player player, int map, Runnable back) {
        Gallery.Exhibit shown = plugin.gallery().exhibit(map);
        if (shown == null || !plugin.galleryOn(player) || !(shown.photographer.equals(player.getUniqueId())
                || player.hasPermission("vystormsnapshot.gallery.moderate"))) return;
        int likes = shown.likes.size();
        plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("panel.unpublish"), plugin.language().plain(player, "qol.lose-likes", "count", likes),
                () -> {
                    if (plugin.galleryOn(player) && plugin.gallery().exhibit(map) == shown) {
                        if (shown.likes.size() != likes) { confirmUnpublish(player, map, back); return; }
                        unpublish(player, map);
                    }
                    back.run();
                }, back, plugin::galleryOn);
    }

    /** Shift-right-click in the gallery: the photographer or a moderator takes a photo down. Internal, not API. */
    public void unpublish(Player player, int map) {
        Gallery.Exhibit exhibit = plugin.gallery().exhibit(map);
        if (exhibit == null) return;
        if (!exhibit.photographer.equals(player.getUniqueId()) && !player.hasPermission("vystormsnapshot.gallery.moderate")) return;
        if (!exhibit.photographer.equals(player.getUniqueId())) {
            plugin.mail.prompt(player, "moderation-reason", "", "", reason -> {
                if (!PhotoCollections.validText(reason, 120) || plugin.gallery().exhibit(map) != exhibit
                        || !player.hasPermission("vystormsnapshot.gallery.moderate")) return;
                if (!plugin.contest().withdraw(map) || !plugin.gallery().moderate(map, reason.strip())) { plugin.language().send(player, "storage-error"); return; }
                plugin.core().message().inbox().send(plugin.host, exhibit.photographer, "photo-removed", "map", map);
                plugin.language().send(player, "gallery-taken-down");
            }, () -> {});
            return;
        }
        boolean entered = plugin.contest() != null && plugin.contest().entries().stream().anyMatch(e -> e.map == map);
        if (entered && !plugin.contest().withdraw(map)) { plugin.language().send(player, "storage-error"); return; }
        plugin.gallery().remove(map);
        if (entered) plugin.language().send(player, "entry-withdrawn", "map", map);
        plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "gallery-taken-down"));
    }

    /** Internal, not API. */
    public void like(Player player, int map) {
        Gallery.Like result = plugin.gallery().like(map, player.getUniqueId());
        if (result == Gallery.Like.LIKED) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.6f);
            Gallery.Exhibit exhibit = plugin.gallery().exhibit(map);
            if (!exhibit.notified.add(player.getUniqueId())) return;
            if (pendingLikes.merge(map, 1, Integer::sum) == 1) plugin.tasks().later(100L, () -> {
                Integer count = pendingLikes.remove(map);
                Player photographer = Bukkit.getPlayer(exhibit.photographer);
                if (count != null && plugin.gallery().exhibit(map) == exhibit && photographer != null && plugin.preference(photographer, "like-alerts", true))
                    plugin.core().compat().platform().sendActionBar(photographer, plugin.language().component(photographer, "likes-summary", "count", count, "map", map));
            });
        } else if (result == Gallery.Like.OWN) {
            plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "gallery-own"));
        }
    }

    /** Shift-click in the gallery: a print of the whole photo, one film per map like a reprint. Internal, not API. */
    public void galleryPrint(Player player, int map) {
        if (plugin.settings.galleryPrints && plugin.gallery().shown(map)) plugin.reprint(player, map, true);
    }
}
