package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.ui.AlbumChest;
import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.photo.internal.RenderBudget;
import at.esoren.vystormsnapshot.render.Palette;
import at.esoren.vystormsnapshot.render.PhotoJob;
import at.esoren.vystormsnapshot.render.PhotoRenderer;
import at.esoren.vystormsnapshot.ui.Album;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.map.MapView;

/** Develops queued photos and handles map delivery and reprints. Server thread only. Internal, not API. */
public final class PhotoLab {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public PhotoLab(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public void clearJobs() { jobs.clear(); }

    private final Palette palette = new Palette();

    // Photos are started on the players' threads and developed on the threads of their places (Folia): concurrent
    List<PhotoJob> jobs = new java.util.concurrent.CopyOnWriteArrayList<>();
    final java.util.LinkedHashMap<UUID, UUID> queue = new java.util.LinkedHashMap<>();
    /** Pairs outstanding writes with their delivery callback. Any thread. */
    record Saving(List<CompletableFuture<Boolean>> writes, java.util.function.Consumer<Boolean> finish) {}
    final List<Saving> saving = new java.util.concurrent.CopyOnWriteArrayList<>();
    final Map<PhotoJob, UUID> developingPlayers = new java.util.concurrent.ConcurrentHashMap<>();
    /** Folia: photos whose next step is running on their region's thread. */
    private final java.util.Set<PhotoJob> stepping = java.util.concurrent.ConcurrentHashMap.newKeySet();

    final Map<Integer, Boolean> attached = new java.util.concurrent.ConcurrentHashMap<>();

    /** The last finished photos for /snapshot status, newest first: format, quality, rays, milliseconds, ticks, seconds. */
    final java.util.Deque<String[]> recentRenders = new java.util.concurrent.ConcurrentLinkedDeque<>();

    /** Reprint from the album: one film per map, free in creative. {@code whole}: every map of a big photo. Internal, not API. */
    public void reprint(Player player, int mapId, boolean whole) {
        planReprint(player, mapId, whole, null);
    }

    private void planReprint(Player player, int mapId, boolean whole, List<Integer> approved) {
        Album.Entry source = plugin.album().entry(mapId);
        if (source == null) { plugin.language().send(player, "missing-tile", "map", mapId); return; }
        int[] tile = whole ? source.tileNumbers() : null;
        int first = tile == null ? mapId : mapId - tile[0] + 1;
        int total = tile == null ? 1 : tile[1];
        List<Integer> copies = new ArrayList<>();
        List<Integer> missing = new ArrayList<>();
        for (int part = 0; part < total; part++) {
            int id = first + part;
            Album.Entry entry = plugin.album().entry(id);
            if (entry == null || !entry.photographer().equals(source.photographer())
                    || (tile != null && !entry.part().equals((part + 1) + "/" + total)) || Bukkit.getMap(id) == null
                    || !java.nio.file.Files.isRegularFile(plugin.store().file(id)))
                missing.add(id);
            else copies.add(id);
        }
        if (!missing.isEmpty() && !copies.equals(approved)) {
            plugin.language().send(player, "missing-tile", "map", missing.toString());
            if (!copies.isEmpty()) plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("panel.print"),
                    plugin.language().plain(player, "partial-print", "count", copies.size(), "total", total),
                    () -> {
                        boolean allowed = source.photographer().equals(player.getUniqueId()) ||
                                (plugin.galleryOn(player) && plugin.settings.galleryPrints && plugin.gallery().shown(first)) ||
                                (plugin.on(Feature.COLLECTIONS) && plugin.collections().data.visible(player.getUniqueId()).stream().anyMatch(c -> c.photos().contains(first)));
                        if (allowed) planReprint(player, mapId, whole, copies);
                    }, () -> {}, Player::isOnline);
            return;
        }
        if (approved != null && !approved.equals(copies)) { reprint(player, mapId, whole); return; }
        if (copies.isEmpty()) return;
        int cost = copies.size();
        boolean free = plugin.settings.film == null || player.getGameMode() == GameMode.CREATIVE;
        if (!free && !player.getInventory().containsAtLeast(new ItemStack(plugin.settings.film), cost)) {
            plugin.cameras.shortage(player, cost);
            return;
        }
        try { plugin.pickup().finish(player.getUniqueId(), null, copies); }
        catch (IOException failure) { pickupError(player, failure); return; }
        if (!free) player.getInventory().removeItem(new ItemStack(plugin.settings.film, cost));
        collectPrints(player);
        player.playSound(player.getLocation(), Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.8f, 1.2f);
    }

    void pickupError(Player player, IOException failure) {
        plugin.host.getLogger().log(Level.WARNING, "Could not update photo pickup", failure);
        if (player != null) plugin.language().send(player, "storage-error");
    }

    /** Internal, not API. */
    public void collectPrints(Player player) {
        try {
            var claim = plugin.pickup().collect(player, id -> {
                MapView view = Bukkit.getMap(id);
                return view == null ? null : AlbumChest.icon(plugin.core().compat().platform(), view, plugin.album().entry(id), plugin.language(), player);
            });
            if (claim.film() > 0) plugin.language().send(player, "film-refund", "count", claim.film());
            if (claim.remainingFilm() > 0) plugin.language().send(player, "film-waiting", "count", claim.remainingFilm());
            if (claim.waiting() > 0) plugin.language().send(player, "prints-waiting", "count", claim.waiting());
        } catch (IOException failure) { pickupError(player, failure); }
    }

    /** Internal, not API. */
    public void finishWrites() {
        for (Saving photo : List.copyOf(saving)) {
            if (photo.writes().stream().anyMatch(write -> !write.isDone())) continue;
            if (!saving.remove(photo)) continue;
            photo.finish().accept(photo.writes().stream().allMatch(write -> !write.isCompletedExceptionally() && write.getNow(false)));
        }
    }

    /**
     * Folia: every photo develops on the thread of the region its camera stands in, one step at a time; the global
     * clock only hands the steps out. Rays into another region end there (they show the sky).
     */
    private void workOnRegions() {
        int left = Math.max(1, jobs.size());
        int rows = RenderBudget.rows(plugin.settings.rowsPerTick, left);
        long budget = RenderBudget.nanos(plugin.settings.tickBudgetMs) / left;
        for (PhotoJob job : List.copyOf(jobs)) {
            if (!stepping.add(job)) continue;
            plugin.tasks().region(job.at(), () -> {
                boolean finished;
                long now = System.nanoTime();
                try { finished = job.step(now + budget, (long) rows * job.width(), palette); }
                catch (RuntimeException failure) {
                    plugin.host.getLogger().log(Level.WARNING, "A photo could not be developed", failure);
                    finished = true;
                }
                boolean done = finished;
                SnapshotThreads.later(plugin, () -> {
                    stepping.remove(job);
                    if (done) {
                        developingPlayers.remove(job);
                        jobs.remove(job);
                        remember(job);
                        return;
                    }
                    UUID owner = developingPlayers.get(job);
                    int percent = owner == null ? -1 : job.progress(System.nanoTime());
                    Player player = percent < 0 ? null : Bukkit.getPlayer(owner);
                    if (player != null) plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "developing").append(Component.text(" " + percent + "%")));
                });
            });
        }
    }

    /** Internal, not API. */
    public void work() {
        finishWrites();
        Map.Entry<UUID, UUID> next = null;
        synchronized (queue) {
            if (!queue.isEmpty() && jobs.size() + plugin.shutter.timerRunning.size() < plugin.settings.maxJobs) next = queue.pollFirstEntry();
        }
        if (next != null) {
            Player player = Bukkit.getPlayer(next.getKey());
            UUID world = next.getValue();
            // the queued photo is taken on the player's thread (Folia)
            if (player != null) SnapshotThreads.onThread(plugin, player, () -> {
                if (player.isOnline() && player.getWorld().getUID().equals(world) && plugin.on(Feature.CAMERA)
                        && plugin.isCamera(player.getInventory().getItemInMainHand()) && plugin.flags().mayTakePhoto(player)) plugin.shoot(player);
            });
        }
        if (jobs.isEmpty()) return;
        if (Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded() && plugin.tasks() != null) { workOnRegions(); return; }
        // two limits per tick for all photos together: rows-per-tick picture rows (as before 1.23.0, shared between the
        // photos) and render-milliseconds-per-tick of server time, split evenly between the photos in progress
        int budget = plugin.settings.rowsPerTick;
        long deadline = System.nanoTime() + RenderBudget.nanos(plugin.settings.tickBudgetMs);
        int left = jobs.size();
        Iterator<PhotoJob> iterator = List.copyOf(jobs).iterator();
        while (iterator.hasNext() && budget > 0) {
            PhotoJob job = iterator.next();
            long now = System.nanoTime();
            if (now >= deadline) break;
            int rows = RenderBudget.rows(budget, left);
            boolean finished = job.step(RenderBudget.deadline(now, deadline, left), (long) rows * job.width(), palette);
            budget -= rows;
            left = Math.max(1, left - 1);
            if (!finished && developingPlayers.containsKey(job)) {
                int percent = job.progress(now);
                if (percent >= 0) {
                    Player owner = Bukkit.getPlayer(developingPlayers.get(job));
                    if (owner != null) plugin.core().compat().platform().sendActionBar(owner, plugin.language().component(owner, "developing").append(Component.text(" " + percent + "%")));
                }
            }
            if (finished) {
                developingPlayers.remove(job);
                jobs.remove(job);
                remember(job);
            }
        }
    }

    PhotoJob dithered(PhotoJob job) {
        if (!plugin.on(Feature.MOB_MODELS)) job.withoutMobClouds();
        return plugin.settings.dithering ? job : job.withoutDithering();
    }

    /** Keeps the numbers of a finished photo for /snapshot status (the last five). */
    private void remember(PhotoJob job) {
        long seconds10 = (System.nanoTime() - job.started()) / 100_000_000L;
        recentRenders.addFirst(new String[]{(job.width() / Optics.SIZE) + "x" + (job.height() / Optics.SIZE), job.quality().id,
                String.format(Locale.ROOT, "%,d", job.rays()), String.format(Locale.ROOT, "%.1f", job.nanos() / 1e6),
                Integer.toString(job.steps()), (seconds10 / 10) + "." + (seconds10 % 10),
                String.format(Locale.ROOT, "%.2f", job.nanos() / 1e6 / Math.max(1, job.steps())),
                String.format(Locale.ROOT, "%.1f", job.deliverNanos() / 1e6)});
        while (recentRenders.size() > 5) recentRenders.removeLast();
    }

    void deliver(UUID ticket, UUID photographer, String name, String worldName, String where, byte[] pixels, int tilesX, int tilesY) {
        var writes = new ArrayList<CompletableFuture<Boolean>>();
        Player player = Bukkit.getPlayer(photographer);
        var world = player != null ? player.getWorld() : Bukkit.getWorld(worldName);
        if (world == null) world = Bukkit.getWorlds().getFirst();
        List<Integer> photos = new ArrayList<>();
        List<Album.Entry> entries = new ArrayList<>();
        String date = LocalDate.now().toString();
        for (int ty = 0; ty < tilesY; ty++) for (int tx = 0; tx < tilesX; tx++) {
            MapView view = develop(world, Format.tile(pixels, tilesX * Optics.SIZE, tx, ty), writes);
            String part = tilesX * tilesY == 1 ? "" : (ty * tilesX + tx + 1) + "/" + (tilesX * tilesY);
            Album.Entry entry = new Album.Entry(view.getId(), photographer, name, worldName, where, date, part, "", tilesX, false);
            entries.add(entry);
            photos.add(view.getId());
        }
        saving.add(new Saving(writes, success -> finishDelivery(photographer, ticket, photos, entries, tilesX, tilesY, writes.isEmpty(), success)));
    }

    private void finishDelivery(UUID photographer, UUID ticket, List<Integer> photos, List<Album.Entry> entries,
                                int tilesX, int tilesY, boolean temporary, boolean success) {
        Player player = Bukkit.getPlayer(photographer);
        if (!success || (!temporary && !plugin.album().addAll(entries))) {
            plugin.pickup().interrupted(ticket);
            if (player != null) { plugin.language().send(player, "storage-error"); SnapshotThreads.onThread(plugin, player, () -> collectPrints(player)); }
            return;
        }
        try { plugin.pickup().finish(photographer, ticket, photos); }
        catch (IOException failure) { pickupError(player, failure); return; }
        if (player == null) return;
        // the prints go into the inventory on the player's thread (Folia)
        SnapshotThreads.onThread(plugin, player, () -> finishDelivery(player, tilesX, tilesY, temporary));
    }

    private void finishDelivery(Player player, int tilesX, int tilesY, boolean temporary) {
        if (!player.isOnline()) return;
        collectPrints(player);
        if (temporary) { plugin.language().send(player, "temporary-photo"); return; }
        plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, tilesX * tilesY == 1 ? "done" : "done-big", "maps", Integer.toString(tilesX * tilesY), "format", tilesX + "x" + tilesY));
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.2f);
    }

    /** New locked map showing the photo; the PNG is written next to the other photos. */
    MapView develop(org.bukkit.World world, byte[] pixels, List<CompletableFuture<Boolean>> writes) {
        MapView view = Bukkit.createMap(world);
        byte[] copy = pixels.clone();
        // saved-photos.enabled off: the photo is not written to disk and shows only until the next restart
        // 1.23.0: written by a background thread (a 6x6 photo cost about 2 s in one tick when written here)
        int id = view.getId();
        if (plugin.on(Feature.SAVED_PHOTOS)) writes.add(plugin.store().saveLater(id, copy, index -> Palette.color((byte) index).getRGB() & 0xFFFFFF,
                failure -> plugin.host.getLogger().log(Level.WARNING, "Could not save photo " + id, failure)));
        prepare(view, copy);
        return view;
    }

    private void prepare(MapView view, byte[] pixels) { prepare(view, new PhotoRenderer(pixels)); }

    private void prepare(MapView view, PhotoRenderer photo) {
        for (var renderer : new ArrayList<>(view.getRenderers())) view.removeRenderer(renderer);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        view.setLocked(true);
        view.addRenderer(photo);
        attached.put(view.getId(), true);
    }

    /** A stored photo gets its renderer now; its PNG is read when a player first sees the map. Internal, not API. */
    public void attach(MapView view) {
        if (view == null || attached.containsKey(view.getId())) return;
        int id = view.getId();
        if (!java.nio.file.Files.isRegularFile(plugin.store().file(id))) return;
        prepare(view, new PhotoRenderer(plugin.store().later(id, rgb -> palette.match(rgb),
                failure -> plugin.host.getLogger().log(Level.WARNING, "Could not load photo " + id, failure))));
    }
}
