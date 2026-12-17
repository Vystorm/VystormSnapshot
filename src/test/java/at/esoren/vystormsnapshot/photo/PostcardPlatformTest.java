package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.ui.AlbumChest;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.TestCore;
import at.esoren.vystormsnapshot.photo.storage.Postcards;
import at.esoren.vystormsnapshot.ui.Album;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.CompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.junit.jupiter.api.Test;

/**
 * Spigot has no {@code Bukkit.getOfflinePlayerIfCached} (Paper API): {@code /snapshot postcard} called it directly and
 * failed there with NoSuchMethodError. The name lookup goes through Core's platform part, which has a Spigot fallback.
 * Without a server, a direct Bukkit call fails here too (no Bukkit server), so this test also shows the old path.
 * Any thread.
 */
class PostcardPlatformTest {
    @Test
    void givenAHeldPhoto_whenThePostcardNamesAnUnknownPlayer_thenTheLookupGoesThroughCoresPlatformPart() throws Exception {
        SnapshotPlugin plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        Path folder = Files.createTempDirectory("snapshot-postcard");
        Album album = new Album(folder.resolve("album.yml"), java.util.logging.Logger.getAnonymousLogger(),
                Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT, PlatformCompatInterface.DEFAULT);
        album.add(new Album.Entry(7, UUID.randomUUID(), "Alex", "world", "", "2026-11-21", ""));
        Lang lang = mock(Lang.class);
        PlatformCompatInterface platform = mock(PlatformCompatInterface.class);
        when(platform.getOfflinePlayerIfCached("Bob")).thenReturn(null);
        CompatInterface compat = mock(CompatInterface.class);
        when(compat.platform()).thenReturn(platform);
        API core = mock(API.class);
        when(core.compat()).thenReturn(compat);
        set(plugin, "album", album);
        set(plugin, "lang", lang);
        set(plugin, "core", core);
        doReturn(new YamlConfiguration()).when(plugin.host).getConfig();

        MapView view = mock(MapView.class);
        when(view.getId()).thenReturn(7);
        MapMeta meta = mock(MapMeta.class);
        when(meta.hasMapView()).thenReturn(true);
        when(meta.getMapView()).thenReturn(view);
        ItemStack photo = mock(ItemStack.class);
        when(photo.getItemMeta()).thenReturn(meta);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(inventory.getItemInMainHand()).thenReturn(photo);
        Player sender = mock(Player.class);
        when(sender.getInventory()).thenReturn(inventory);

        assertDoesNotThrow(() -> plugin.postcard(sender, "Bob", null));
        verify(platform).getOfflinePlayerIfCached("Bob");
        verify(lang).send(sender, "postcard.unknown", "player", "Bob");
    }

    @Test void missingMapStaysQueuedWhileTheNextCardIsDelivered(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
        var plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        var core = mock(API.class, RETURNS_DEEP_STUBS);
        var lang = mock(Lang.class);
        var mailbox = new Postcards(folder.resolve("postcards.yml"), Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT);
        set(plugin, "core", core);
        set(plugin, "lang", lang);
        set(plugin, "album", mock(Album.class));
        set(plugin, "postcards", mailbox);
        doReturn(new YamlConfiguration()).when(plugin.host).getConfig();
        Player viewer = mock(Player.class, RETURNS_DEEP_STUBS);
        UUID id = UUID.randomUUID();
        when(viewer.getUniqueId()).thenReturn(id);
        var missing = new Postcards.Card(1, UUID.randomUUID(), "Alex", "", 0);
        var ready = new Postcards.Card(2, UUID.randomUUID(), "Sam", "", 1);
        assertTrue(mailbox.keep(id, missing));
        assertTrue(mailbox.keep(id, ready));
        when(viewer.getInventory().firstEmpty()).thenReturn(0);
        var map = mock(MapView.class);
        var item = mock(ItemStack.class);
        PlatformCompatInterface platform = core.compat().platform();
        when(platform.lore(item)).thenReturn(java.util.List.of());
        when(lang.component(eq(viewer), eq("postcard.lore"), any(Object[].class)))
                .thenReturn(net.kyori.adventure.text.Component.empty());
        try (var maps = mockStatic(org.bukkit.Bukkit.class); var icons = mockStatic(AlbumChest.class)) {
            maps.when(() -> org.bukkit.Bukkit.getMap(2)).thenReturn(map);
            icons.when(() -> AlbumChest.icon(platform, map, null, lang, viewer)).thenReturn(item);
            plugin.collectPostcards(viewer, true);
        }
        verify(viewer.getInventory()).setItem(0, item);
        assertEquals(java.util.List.of(missing), new Postcards(folder.resolve("postcards.yml"),
                Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT).waiting(id));
        verify(lang).send(viewer, "qol.remaining", "count", 1);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        var field = SnapshotPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
