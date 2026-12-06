package at.esoren.vystormsnapshot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StandaloneTest {
    @TempDir Path folder;

    @Test void startsWithoutCore() throws Exception {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("Vystorm.vystorm_core.API"));
        var descriptor = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/plugin.yml").toFile());
        var entry = Class.forName(descriptor.getString("main")).asSubclass(JavaPlugin.class);
        var plugin = mock(entry, CALLS_REAL_METHODS);
        var server = mock(Server.class);
        var manager = mock(PluginManager.class);
        var scheduler = mock(BukkitScheduler.class);
        var meta = mock(ItemMeta.class);
        var data = mock(PersistentDataContainer.class);
        when(meta.getPersistentDataContainer()).thenReturn(data);
        doReturn(server).when(plugin).getServer();
        doReturn("VystormSnapshot").when(plugin).getName();
        doReturn("vystormsnapshot").when(plugin).namespace();
        doReturn(folder.toFile()).when(plugin).getDataFolder();
        var config = new YamlConfiguration();
        var pack = Files.createFile(folder.resolve("camera-pack.zip"));
        config.set("rendering.resource-pack", pack.getFileName().toString());
        doReturn(config).when(plugin).getConfig();
        doReturn(Logger.getAnonymousLogger()).when(plugin).getLogger();
        when(server.getPluginManager()).thenReturn(manager);
        when(server.getScheduler()).thenReturn(scheduler);

        try (var bukkit = mockStatic(Bukkit.class);
             var items = mockConstruction(ItemStack.class,
                 (item, context) -> when(item.getItemMeta()).thenReturn(meta));
             var recipes = mockConstruction(ShapedRecipe.class, withSettings().defaultAnswer(RETURNS_SELF))) {
            bukkit.when(Bukkit::getServer).thenReturn(server);
            bukkit.when(Bukkit::getPluginManager).thenReturn(manager);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            plugin.onEnable();
            var load = org.mockito.ArgumentCaptor.forClass(Runnable.class);
            verify(scheduler).runTaskAsynchronously(same(plugin), load.capture());
            var textures = mock(BlockTextures.class);
            try (var packs = mockStatic(BlockTextures.class)) {
                packs.when(() -> BlockTextures.load(pack)).thenReturn(textures);
                load.getValue().run();
                packs.verify(() -> BlockTextures.load(pack));
            }
            var listener = org.mockito.ArgumentCaptor.forClass(LiteMode.class);
            verify(manager).registerEvents(listener.capture(), same(plugin));
            var join = mock(org.bukkit.event.player.PlayerJoinEvent.class);
            var player = mock(org.bukkit.entity.Player.class);
            when(join.getPlayer()).thenReturn(player);
            listener.getValue().join(join);
            verify(player, never()).sendMessage(anyString());
            when(player.isOp()).thenReturn(true);
            listener.getValue().join(join);
            verify(player).sendMessage(LiteMode.NOTICE);
            assertEquals(1, recipes.constructed().size());
            verify(recipes.constructed().getFirst()).shape("III", "IGI", "IRI");
            var click = mock(org.bukkit.event.player.PlayerInteractEvent.class);
            var camera = items.constructed().getFirst();
            when(camera.hasItemMeta()).thenReturn(true);
            when(data.has(new org.bukkit.NamespacedKey(plugin, "camera"),
                    org.bukkit.persistence.PersistentDataType.BYTE)).thenReturn(true);
            when(click.getItem()).thenReturn(camera);
            when(click.getHand()).thenReturn(org.bukkit.inventory.EquipmentSlot.HAND);
            when(click.getAction()).thenReturn(org.bukkit.event.block.Action.LEFT_CLICK_AIR);
            when(click.getPlayer()).thenReturn(player);
            listener.getValue().click(click);
            verify(scheduler, never()).runTaskTimer(same(plugin), any(Runnable.class), anyLong(), anyLong());
            when(player.hasPermission("vystormsnapshot.use")).thenReturn(true);
            when(player.getGameMode()).thenReturn(org.bukkit.GameMode.CREATIVE);
            var eye = new Location(mock(World.class), 0, 64, 0);
            when(player.getEyeLocation()).thenReturn(eye);
            try (var shots = mockConstruction(PhotoJob.class, (job, context) -> {
                assertSame(textures, context.arguments().get(10));
                assertEquals(Quality.FINE, context.arguments().get(12));
            })) {
                listener.getValue().click(click);
                assertEquals(1, shots.constructed().size());
            }
            verify(scheduler).runTaskTimer(same(plugin), any(Runnable.class), eq(1L), eq(1L));
            plugin.onDisable();
        }
    }

    @Test void developsOneMapAndRestoresItsPixelsFromDisk() throws Exception {
        var world = mock(World.class);
        var result = new AtomicReference<byte[]>();
        var shot = PhotoJob.lite(new Location(world, 0, 64, 0), null, BlockTextures.EMPTY, result::set);
        assertEquals(Quality.FINE, shot.quality());
        var palette = new Palette();
        assertFalse(shot.step(0L, 1024, palette));
        assertEquals(1, shot.developed(), "yield after the current Fine pixel when the tick budget expires");
        assertFalse(shot.step(8, palette));
        assertNull(result.get());
        assertTrue(shot.step(120, palette));
        byte[] pixels = result.get();
        assertEquals(128 * 128, pixels.length);
        assertEquals(2L * pixels.length, shot.rays(), "two samples suffice for this empty sky");
        // the same Fine shot developed in one pass must give the same picture as the one split over ticks
        var whole = new AtomicReference<byte[]>();
        var once = PhotoJob.lite(new Location(world, 0, 64, 0), null, BlockTextures.EMPTY, whole::set);
        assertTrue(once.step(128, palette));
        assertArrayEquals(whole.get(), pixels, "Lite sky must not depend on where the tick budget cut the rows");
        // 1.24.0 Fine with the calm-sky dithering, same empty world at time 0 (v1.23.0 gave 421e55dc...)
        assertEquals("5bada473e64a20ee77bc70a5d1c33d67cc09646c1a2cd0b1a693a07708dbb06a",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pixels)),
                "Lite sky must match the released Fine image across tick boundaries");
        var store = new PhotoStore(folder, Files::write);
        store.save(42, pixels, index -> index & 255);
        var reopened = new PhotoStore(folder, Files::write);
        assertArrayEquals(pixels, reopened.later(42, rgb -> rgb, failure -> fail(failure)).get());
    }
}
