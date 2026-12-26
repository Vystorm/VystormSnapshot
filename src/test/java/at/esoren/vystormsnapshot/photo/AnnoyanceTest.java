package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.ui.AlbumChest;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.TestCore;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.photo.storage.PhotoCollections;
import at.esoren.vystormsnapshot.photo.storage.PhotoContest;
import at.esoren.vystormsnapshot.photo.storage.PhotoPickup;
import at.esoren.vystormsnapshot.photo.storage.PhotoStore;
import at.esoren.vystormsnapshot.photo.storage.Postcards;
import at.esoren.vystormsnapshot.render.PhotoRenderer;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.Gallery;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.java.JavaPlugin;
import static org.mockito.Mockito.*;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises annoyance behaviour. Any thread. */
class AnnoyanceTest {
    @TempDir Path directory;
    private static final AtomicFilesInterface FILES =
            AtomicFilesInterface.DEFAULT;
    private static final PlatformCompatInterface PLATFORM =
            PlatformCompatInterface.DEFAULT;
    private static final Logger LOG = Logger.getAnonymousLogger();

    @Test void interruptedFilmIsClaimedInPartsExactlyOnce() throws Exception {
        UUID owner = UUID.randomUUID();
        var pickup = new PhotoPickup(directory.resolve("pickup"), FILES::write);
        UUID ticket = pickup.reserve(owner, "EGG", 32);
        assertTrue(pickup.refunds(owner).isEmpty());
        var restarted = new PhotoPickup(directory.resolve("pickup"), FILES::write);
        assertEquals(new PhotoPickup.Refund("EGG", 32), restarted.refunds(owner).get(ticket));
        restarted.returnFilm(owner, ticket, 16);
        assertEquals(16, restarted.refunds(owner).get(ticket).count());
        restarted.returnFilm(owner, ticket, 16);
        assertTrue(restarted.refunds(owner).isEmpty());
    }

    @Test void wallSearchPrivacyAndLabelsSurviveReload() {
        Path path = directory.resolve("album.yml");
        var album = new Album(path, LOG, FILES, PLATFORM);
        UUID owner = UUID.randomUUID();
        var tiles = java.util.stream.IntStream.range(0, 64).mapToObj(i ->
                new Album.Entry(100 + i, owner, "Pat", "world", "1 2 3", "", (i + 1) + "/64", "snow", 8, false)).toList();
        album.addAll(tiles);
        assertEquals(List.of(100), album.shots(owner, "world", "snow").stream().map(Album.Entry::map).toList());
        assertTrue(album.entry(111).tileLabel().contains("↔ 4 ↕ 2"));
        assertFalse(album.entry(111).sharedLocation());
        assertFalse(album.shareLocation(UUID.randomUUID(), 111, true));
        assertTrue(album.shareLocation(owner, 111, true));
        var restored = new Album(path, LOG, FILES, PLATFORM);
        assertTrue(restored.entry(163).sharedLocation());
        restored.showLocation = false;
        assertEquals("", restored.entry(100).where());
        assertFalse(restored.entry(111).sharedLocation());
    }

    @Test void moderatorHoldSurvivesRestartUntilReleased() {
        Path path = directory.resolve("gallery.yml");
        var gallery = new Gallery(path, LOG, FILES, PLATFORM);
        UUID owner = UUID.randomUUID();
        gallery.publish(5, owner, "Pat", "", 0);
        assertTrue(gallery.moderate(5, "spoiler"));
        var restored = new Gallery(path, LOG, FILES, PLATFORM);
        restored.publish(5, owner, "Pat", "", 1);
        assertFalse(restored.shown(5));
        assertEquals("spoiler", restored.hold(5));
        assertTrue(restored.release(5));
        restored.publish(5, owner, "Pat", "", 2);
        assertTrue(restored.shown(5));
    }

    @Test void postcardChoicesAndQuotaCommitWithTheCard() {
        Path path = directory.resolve("postcards.yml");
        var cards = new Postcards(path, FILES);
        UUID owner = UUID.randomUUID(), sender = UUID.randomUUID();
        assertTrue(cards.deliveryMode(owner, true));
        assertTrue(cards.block(owner, sender, true));
        var restored = new Postcards(path, FILES);
        assertTrue(restored.inboxOnly(owner));
        assertTrue(restored.blocked(owner, sender));
        assertTrue(restored.block(owner, sender, false));
        long now = System.currentTimeMillis();
        assertTrue(restored.keep(owner, new Postcards.Card(7, sender, "Pat", "Hi", now), true));
        restored = new Postcards(path, FILES);
        assertEquals(1, restored.pending(owner));
        assertEquals(1440, restored.minutesUntilAllowed(sender, now, 1));
        assertEquals(0, restored.minutesUntilAllowed(sender, now + 86_400_000, 1));
    }

    @Test void collectionSelectionChecksOwnerAndLimitsWithoutPartialWrites() {
        var albums = new PhotoCollections(directory.resolve("collections.yml"), LOG, FILES);
        UUID owner = UUID.randomUUID();
        albums.create(owner, "été");
        UUID id = albums.own(owner, "été").id();
        assertEquals(PhotoCollections.Result.DENIED, albums.addPhotos(UUID.randomUUID(), id, List.of(1)));
        assertEquals(PhotoCollections.Result.SAVED, albums.addPhotos(owner, id, List.of(3, 5, 3)));
        assertEquals(PhotoCollections.Result.LIMIT, albums.addPhotos(owner, id, java.util.stream.IntStream.range(0,201).boxed().toList()));
        assertEquals(List.of(3, 5), albums.get(id).photos());
    }

    @Test void previewShowsIndependentTilesInWallOrder() throws Exception {
        var store = new PhotoStore(directory, FILES::write);
        store.save(8, new byte[128 * 128], i -> 0x112233);
        store.save(9, new byte[128 * 128], i -> 0x445566);
        var image = store.preview(List.of(8, 9), 2);
        assertEquals(0x112233, image[0][0]);
        assertEquals(0x445566, image[0][image[0].length - 1]);
        assertThrows(IOException.class, () -> store.preview(List.of(8, 10), 2));
    }

    @Test void subjectPriorityAccountsForDirectionAndFormat() {
        var camera = new Optics.Camera(0, 0, 90, 256, 128);
        assertTrue(camera.inFrame(new org.bukkit.util.Vector(3, 1, 5)));
        assertFalse(camera.inFrame(new org.bukkit.util.Vector(0, 0, -5)));
        assertFalse(camera.inFrame(new org.bukkit.util.Vector(0, 4, 5)));
    }

    @Test void repairedPngIsReadAfterDelayAndDrawnOnlyOnce() {
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var renderer = new PhotoRenderer(() -> reads.incrementAndGet() == 1 ? null : new byte[]{42}, clock::get);
        var canvas = mock(org.bukkit.map.MapCanvas.class);
        renderer.render(null, canvas, null);
        clock.set(29_999);
        renderer.render(null, canvas, null);
        assertEquals(1, reads.get());
        clock.set(30_000);
        renderer.render(null, canvas, null);
        renderer.render(null, canvas, null);
        assertEquals(2, reads.get());
        verify(canvas).setPixel(0, 0, (byte) 42);
    }

    @Test void failedPngWriteReportsFailureToTheDeliveryStep() throws Exception {
        var store = new PhotoStore(directory, (path, png) -> { throw new IOException("disk full"); });
        var errors = new ArrayList<Exception>();
        var saved = store.saveLater(1, new byte[128 * 128], i -> 0, errors::add);
        assertFalse(saved.get(5, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals("disk full", errors.getFirst().getMessage());
        assertTrue(store.close(5000));
    }

    @Test void malformedCaptureOptionsAreRejectedBeforeMapCreation() throws Exception {
        var plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        var lang = mock(Lang.class);
        var language = SnapshotPlugin.class.getDeclaredField("lang");
        language.setAccessible(true);
        language.set(plugin, lang);
        plugin.lab.jobs = new ArrayList<>();
        plugin.settings.maxJobs = 3;
        var sender = mock(CommandSender.class);
        var world = mock(World.class);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
            plugin.capture(sender, new String[]{"capture", "world", "0", "64", "0", "0", "0", "2x9"});
            plugin.capture(sender, new String[]{"capture", "world", "0", "64", "0", "0", "0", "2x2", "fien"});
            verify(lang, times(2)).send(sender, "capture-options");
            bukkit.verify(() -> Bukkit.createMap(world), never());
        }
    }

    @Test void offlinePrizeAndWithdrawalAreDurable() {
        var file = directory.resolve("contest.yml");
        var files = AtomicFilesInterface.DEFAULT;
        var contest = new PhotoContest(file, files);
        var owner = UUID.randomUUID();
        contest.start("Snow", 0, 1000);
        contest.enter(1, owner, "Pat", 1);
        assertTrue(contest.withdraw(1));
        assertTrue(new PhotoContest(file, files).entries().isEmpty());
        contest.enter(2, owner, "Pat", 2);
        contest.close(100);
        assertEquals(100, new PhotoContest(file, files).claimXp(owner));
        assertEquals(0, new PhotoContest(file, files).claimXp(owner));
    }

    @Test void failedContestWriteCanBeRetried() throws Exception {
        var file = directory.resolve("contest.yml");
        var contest = new PhotoContest(file, AtomicFilesInterface.DEFAULT);
        contest.start("Snow", 0, 1000);
        Files.delete(file);
        Files.createDirectory(file);
        Files.createFile(file.resolve("block"));
        assertEquals("unavailable", contest.enter(1, UUID.randomUUID(), "Pat", 1));
        assertTrue(contest.entries().isEmpty());
        assertNull(contest.close());
        assertTrue(contest.running(5));
    }

    @Test void pendingPrintsSurviveRestartAndRetainWallOrder() throws Exception {
        UUID owner = UUID.randomUUID();
        var files = AtomicFilesInterface.DEFAULT;
        var pickup = new PhotoPickup(directory, files::write);
        UUID ticket = pickup.reserve(owner, "PAPER", 3);
        pickup.finish(owner, ticket, List.of(12, 13, 14));
        var restarted = new PhotoPickup(directory, files::write);
        assertEquals(List.of(12, 13, 14), restarted.maps(owner));
        restarted.removeMaps(owner, List.of(12, 13));
        assertEquals(List.of(14), pickup.maps(owner));
        assertTrue(restarted.refunds(owner).isEmpty());
    }

    @Test void albumChestRejectsUnassignedPrintGestures() throws Exception {
        var type = Class.forName(AlbumChest.class.getName() + "$Holder");
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        var holder = (InventoryHolder) constructor.newInstance();
        var field = type.getDeclaredField("maps");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var maps = (List<Integer>) field.get(holder);
        maps.add(9);
        var plugin = mock(SnapshotPlugin.class);
        var platform = mock(InventoryCompatInterface.class);
        var click = mock(InventoryClickEvent.class);
        var chest = mock(Inventory.class);
        var player = mock(Player.class);
        when(platform.top(click.getView())).thenReturn(chest);
        when(click.getClickedInventory()).thenReturn(chest);
        when(click.getWhoClicked()).thenReturn(player);
        when(chest.getHolder()).thenReturn(holder);
        var listener = new AlbumChest.Clicks(plugin, platform);
        for (var gesture : List.of(ClickType.NUMBER_KEY, ClickType.DROP,
                ClickType.CONTROL_DROP, ClickType.SWAP_OFFHAND)) {
            when(click.getClick()).thenReturn(gesture);
            listener.onClick(click);
        }
        verify(plugin, never()).reprint(any(), anyInt(), anyBoolean());
        when(click.getClick()).thenReturn(ClickType.LEFT);
        listener.onClick(click);
        verify(plugin).reprint(player, 9, false);
    }

    @Test void galleryWarnsOnceAndLogsRecovery() throws Exception {
        var log = mock(Logger.class);
        var parent = directory.resolve("storage");
        var gallery = new Gallery(parent.resolve("gallery.yml"), log, FILES, PLATFORM);
        Files.createFile(parent);
        gallery.publish(1, UUID.randomUUID(), "Pat", "", 0);
        gallery.flush();
        gallery.flush();
        verify(log).warning(contains("Could not save gallery.yml"));
        Files.delete(parent);
        Files.createDirectory(parent);
        gallery.flush();
        verify(log).info(contains("recovered"));
        assertTrue(new Gallery(parent.resolve("gallery.yml"), LOG, FILES, PLATFORM).shown(1));
    }

    @Test void givingACameraChecksInventoryAcceptance() throws Exception {
        var plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        var lang = mock(Lang.class);
        var field = SnapshotPlugin.class.getDeclaredField("lang");
        field.setAccessible(true);
        field.set(plugin, lang);
        var sender = mock(CommandSender.class);
        var player = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        var camera = mock(ItemStack.class);
        when(player.getName()).thenReturn("Pat");
        when(player.getInventory()).thenReturn(inventory);
        doReturn(camera).when(plugin).camera(player);
        when(inventory.addItem(camera)).thenReturn(new HashMap<>(Map.of(0, camera)));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayerExact("Pat")).thenReturn(player);
            plugin.give(sender, "Pat");
        }
        verify(lang).send(sender, "camera-full", "player", "Pat");
        verify(lang, never()).send(sender, "given", "player", "Pat");
    }

    @Test void collectionLeavesUnavailableAndOverflowPrintsForLater() throws Exception {
        UUID owner = UUID.randomUUID();
        var pickup = new PhotoPickup(directory, FILES::write);
        pickup.finish(owner, null, List.of(1, 2, 3));
        var player = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        when(player.getUniqueId()).thenReturn(owner);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getStorageContents()).thenReturn(new ItemStack[1]);
        var print = mock(ItemStack.class);
        var claim = pickup.collect(player, id -> id == 1 ? null : print);
        assertEquals(2, claim.waiting());
        assertEquals(List.of(1, 3), pickup.maps(owner));
        verify(inventory).setItem(0, print);
    }

    @Test void compactQueuesRejectAnotherRequestAtCapacityAndCancelWithoutPayment() throws Exception {
        var host = mock(JavaPlugin.class);
        when(host.getName()).thenReturn("VystormSnapshot");
        when(host.namespace()).thenReturn("vystormsnapshot");
        var plugin = new SnapshotPlugin(host);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.hasPermission("vystormsnapshot.use")).thenReturn(true);
        var world = mock(World.class);
        when(player.getWorld()).thenReturn(world);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        var pdc = mock(PersistentDataContainer.class);
        when(player.getPersistentDataContainer()).thenReturn(pdc);
        var lang = mock(Lang.class);
        var language = SnapshotPlugin.class.getDeclaredField("lang");
        language.setAccessible(true);
        language.set(plugin, lang);
        var timers = Shutter.class.getDeclaredField("timerRunning");
        timers.setAccessible(true);
        @SuppressWarnings("unchecked") var reserved = (Map<UUID, Object>) timers.get(plugin.shutter);
        for (int i = 0; i < 3; i++) reserved.put(UUID.randomUUID(), new Object());
        var shutter = SnapshotPlugin.class.getDeclaredMethod("shoot", Player.class);
        shutter.setAccessible(true);
        shutter.invoke(plugin, player);
        verify(lang).send(player, "photo-queued", "position", 1);
        shutter.invoke(plugin, player);
        verify(lang).send(player, "timer-cancelled");
        verify(player, never()).getInventory();
    }

    @Test void archiveKeepsExistingMapReadableAndIsIdempotent() throws Exception {
        PhotoStore store = new PhotoStore(directory, AtomicFilesInterface.DEFAULT::write);
        store.save(42, new byte[128 * 128], i -> 0x224466);
        store.archive(List.of(42));
        store.archive(List.of(42));
        assertEquals(0x224466, store.load(42)[0]);
        assertEquals(List.of(42), store.ids());
        assertFalse(Files.exists(directory.resolve("42.png")));
    }

    @Test void invalidStoreRepairKeepsTheLiveRows() throws Exception {
        var path = directory.resolve("album.yml");
        var album = new Album(path, Logger.getAnonymousLogger(),
                AtomicFilesInterface.DEFAULT, PlatformCompatInterface.DEFAULT);
        var owner = UUID.randomUUID();
        album.add(new Album.Entry(1, owner, "Pat", "world", "", "", ""));
        Files.writeString(path, "photos: {2: {by: invalid}}");
        assertThrows(IllegalArgumentException.class, () -> album.reloadRepaired(Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT));
        assertEquals(owner, album.entry(1).photographer());
        Files.writeString(path, "photos: {'2': {by: '" + owner + "'}}");
        album.reloadRepaired(Vystorm.vystorm_core.config.YamlFilesInterface.DEFAULT);
        assertNull(album.entry(1));
        assertEquals(owner, album.entry(2).photographer());
    }

    @Test void internationalCollectionNames() {
        for (String name : List.of("Schön", "照片", "Зима")) assertTrue(PhotoCollections.validName(name));
        assertFalse(PhotoCollections.validName("bad.path"));
    }

    @Test void malformedSizeIsRejected() {
        assertNull(Format.parse("2x1x"));
    }

    @Test void postcardAllowanceSurvivesRestart() {
        var file = directory.resolve("postcards.yml");
        var files = AtomicFilesInterface.DEFAULT;
        var sender = UUID.randomUUID();
        long now = System.currentTimeMillis();
        assertTrue(new Postcards(file, files).keep(UUID.randomUUID(), new Postcards.Card(1, sender, "Pat", "", now), true));
        assertFalse(new Postcards(file, files).mayBeSent(sender, now, 1));
    }
}
