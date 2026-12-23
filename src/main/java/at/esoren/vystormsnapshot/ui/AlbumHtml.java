package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;

import Vystorm.vystorm_core.screen.HtmlAction;
import Vystorm.vystorm_core.screen.HtmlScreen;
import Vystorm.vystorm_core.screen.HtmlScreenHandle;
import Vystorm.vystorm_core.screen.ScreenWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

/**
 * The album on Core's HTML screens (1.28.0, Core 0.90.0 with {@code screen-html}). Only loaded after
 * {@link #available()} said yes, so older Core never sees these classes. Every button runs the album's own actions
 * (same checks, film cost and messages). Player's thread. Internal, not API.
 */
public final class AlbumHtml {
    private final SnapshotPlugin plugin;

    /** What one open album shows now. */
    static final class State {
        int page; String query; int confirm = -1; Consumer<Player> menu = p -> {};
        State(int page, String query) { this.page = page; this.query = query; }
    }

    /** Internal, not API. */
    public AlbumHtml(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Whether this Core draws HTML screens. Internal, not API. */
    public static boolean available() {
        try { return Vystorm.vystorm_core.CoreApi.has("screen-html"); }
        catch (RuntimeException | LinkageError olderCore) { return false; }
    }

    /**
     * Opens the album as an HTML screen; {@code fallback} opens the old menu for players whose client cannot show it.
     * False when it could not be opened at all (the caller opens the old menu). Internal, not API.
     */
    public boolean open(Player player, int page, String query, Consumer<Player> fallback) {
        State state = new State(Math.max(0, page), query);
        state.menu = fallback;
        HtmlScreen screen = HtmlScreen.builder("snapshot-album", render(player, state)).css(AlbumPage.CSS)
                .grid(new ScreenWidget.MapGrid(6, 5))
                .onAction((handle, action) -> act(handle, action, state))
                .fallback(fallback)
                .build();
        try { return plugin.core().gui().screens().openHtml(plugin.host, player, screen) != null; }
        catch (RuntimeException | LinkageError failure) {
            plugin.host.getLogger().fine("HTML album not available: " + failure);
            return false;
        }
    }

    String render(Player player, State state) {
        var lang = plugin.language();
        List<at.esoren.vystormsnapshot.ui.Album.Entry> shots = plugin.album().shots(player.getUniqueId(), null,
                SnapshotPlugin.enabled(plugin, Feature.SEARCH) ? state.query : null);
        int pages = Math.max(1, (shots.size() + AlbumPage.PER_PAGE - 1) / AlbumPage.PER_PAGE);
        state.page = Math.min(state.page, pages - 1);
        boolean gallery = plugin.galleryOn(player);
        List<AlbumPage.Photo> photos = new ArrayList<>();
        for (var shot : shots.subList(state.page * AlbumPage.PER_PAGE, Math.min(shots.size(), (state.page + 1) * AlbumPage.PER_PAGE))) {
            List<Integer> tiles = plugin.album().set(shot.map());
            int across = shot.width() > 0 && tiles.size() % shot.width() == 0 ? shot.width() : tiles.size();
            String all = price(player, tiles.size());
            photos.add(new AlbumPage.Photo(tiles.getFirst(), tiles, across, plugin.captionsOn() ? shot.caption() : "", shot.date(),
                    gallery && plugin.gallery().exhibit(tiles.getFirst()) != null, price(player, 1), all,
                    lang.plain(player, "html-album.confirm-all", "maps", tiles.size(), "price", all)));
        }
        var labels = new AlbumPage.Labels(lang.plain(player, "menu-album"), lang.plain(player, "panel.empty"),
                lang.plain(player, "panel.page", "page", state.page + 1, "pages", pages), lang.plain(player, "panel.print"),
                lang.plain(player, "panel.print-all"), lang.plain(player, "panel.postcard"), lang.plain(player, "panel.publish"),
                lang.plain(player, "collections.previous"), lang.plain(player, "collections.next"), lang.plain(player, "panel.search"),
                lang.plain(player, "html-album.classic"), lang.plain(player, "html-album.print-yes"), lang.plain(player, "html-album.print-no"));
        return AlbumPage.html(photos, state.page, pages, labels, new AlbumPage.Options(plugin.postcardsOn(player), gallery,
                SnapshotPlugin.enabled(plugin, Feature.SEARCH), state.query, state.confirm));
    }

    /** The film cost of {@code maps} prints as plain text (as the chest album shows it in the lore). */
    private String price(Player player, int maps) {
        try { return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(plugin.price(player, maps)); }
        catch (RuntimeException | LinkageError unavailable) { return ""; }
    }

    void act(HtmlScreenHandle handle, HtmlAction action, State state) {
        Player player = handle.player();
        AlbumPage.Click click = AlbumPage.click(action.elementId());
        if (click == null || plugin.off(player, Feature.ALBUM)) return;
        switch (click.action()) {
            case "page" -> { state.page = Math.max(0, click.value()); state.confirm = -1; }
            case "cancel" -> state.confirm = -1;
            case "classic" -> {
                handle.close();
                state.menu.accept(player);
                return;
            }
            case "search" -> {
                String q = action.form().getOrDefault("q", "").strip();
                state.query = q.isEmpty() ? null : q;
                state.page = 0;
            }
            default -> {
                var photo = plugin.album().entry(click.value());
                if (photo == null || !photo.photographer().equals(player.getUniqueId())) { plugin.language().send(player, "denied"); return; }
                switch (click.action()) {
                    case "print" -> plugin.reprint(player, click.value(), false);
                    case "print-all" -> state.confirm = click.value();
                    case "confirm-all" -> { state.confirm = -1; plugin.reprint(player, click.value(), true); }
                    case "publish" -> { if (plugin.galleryOn(player)) plugin.publish(player, click.value()); else plugin.language().send(player, "denied"); }
                    case "postcard" -> {
                        if (!plugin.postcardsOn(player)) { plugin.language().send(player, "denied"); return; }
                        handle.close();
                        int page = state.page; String query = state.query;
                        plugin.postcardByName(player, click.value(), null, () -> { if (player.isOnline()) plugin.openAlbum(player, page, null, query); });
                        return;
                    }
                    default -> { return; }
                }
            }
        }
        if (handle.isOpen()) handle.setHtml(render(player, state));
    }
}
