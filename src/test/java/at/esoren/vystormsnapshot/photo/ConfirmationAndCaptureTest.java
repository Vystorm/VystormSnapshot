package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.TestCore;
import at.esoren.vystormsnapshot.photo.storage.PhotoContest;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.Gallery;
import at.esoren.vystormsnapshot.ui.SnapshotPanelTest;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.compat.dialog.DialogResponseView;
import Vystorm.vystorm_core.lang.Lang;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercises confirmation and capture behaviour. Any thread. */
class ConfirmationAndCaptureTest {
    @TempDir Path dir;
    SnapshotPlugin plugin;
    API core;
    Lang lang;
    Player player;
    final UUID owner = UUID.randomUUID();

    void field(String name, Object value) throws Exception {
        var field = SnapshotPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    @BeforeEach void setup() throws Exception {
        plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        core = mock(API.class, RETURNS_DEEP_STUBS);
        field("core", core);
        lang = SnapshotPanelTest.languages();
        field("lang", lang);
        player = mock(Player.class);
        when(player.locale()).thenReturn(java.util.Locale.US);
        when(player.getUniqueId()).thenReturn(owner);
        when(player.hasPermission("vystormsnapshot.admin")).thenReturn(true);
        when(player.hasPermission("vystormsnapshot.use")).thenReturn(true);
    }

    @Test void galleryAndAlbumRemovalAwaitConfirmationAndIgnoreReplacedExhibits() throws Exception {
        var files = Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT;
        var platform = Vystorm.vystorm_core.compat.PlatformCompatInterface.DEFAULT;
        var logger = java.util.logging.Logger.getAnonymousLogger();
        var gallery = new Gallery(dir.resolve("gallery.yml"), logger, files, platform);
        var album = new Album(dir.resolve("album.yml"), logger, files, platform);
        album.add(new Album.Entry(7, owner, "Alex", "world", "", "today", ""));
        field("gallery", gallery);
        field("album", album);
        doReturn(true).when(plugin).galleryOn(player);
        gallery.publish(7, owner, "Alex", "today", 10);
        gallery.exhibit(7).likes.add(UUID.randomUUID());
        Runnable back = mock(Runnable.class);
        plugin.chestPublish(player, 7, back);
        var yes = ArgumentCaptor.forClass(Runnable.class);
        verify(core.dialogs()).confirm(eq(plugin.host), eq(player), anyString(), contains("1 likes"), yes.capture(), eq(back), any());
        assertTrue(gallery.shown(7));
        gallery.remove(7);
        gallery.publish(7, owner, "Alex", "today", 12);
        yes.getValue().run();
        assertTrue(gallery.shown(7));
        plugin.confirmUnpublish(player, 7, back);
        verify(core.dialogs()).confirm(eq(plugin.host), eq(player), anyString(), contains("0 likes"), yes.capture(), eq(back), any());
        yes.getValue().run();
        assertFalse(gallery.shown(7));
    }

    @Test void contestEndCannotSettleTheNextContest() throws Exception {
        var contest = new PhotoContest(dir.resolve("contest.yml"), Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT);
        field("contest", contest);
        doReturn(true).when(plugin).contestEnabled();
        contest.start("Coast", System.currentTimeMillis(), 3_600_000);
        plugin.contestAdmin(player, "end", null, null);
        var yes = ArgumentCaptor.forClass(Runnable.class);
        verify(core.dialogs()).confirm(eq(plugin.host), eq(player), anyString(), contains("Coast"), yes.capture(), any(), any());
        assertEquals("Coast", contest.theme());
        contest.close();
        contest.start("Mountains", System.currentTimeMillis(), 7200000);
        yes.getValue().run();
        assertEquals("Mountains", contest.theme());
    }

    @Test void consoleMustPreviewTheContestBeforeConfirmingIt() throws Exception {
        var contest = new PhotoContest(dir.resolve("contest.yml"), Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT);
        field("contest", contest);
        doReturn(true).when(plugin).contestEnabled();
        var console = mock(org.bukkit.command.ConsoleCommandSender.class);
        when(console.hasPermission("vystormsnapshot.admin")).thenReturn(true);
        when(console.getName()).thenReturn("console");
        contest.start("Coast", System.currentTimeMillis(), 3_600_000);
        try (var server = mockStatic(org.bukkit.Bukkit.class)) {
            plugin.contestAdmin(console, "end", null, null);
            assertEquals("Coast", contest.theme());
            plugin.contestAdmin(console, "end", "confirm", null);
            assertNull(contest.theme());
            assertEquals("Coast", contest.last().orElseThrow().theme());
        }
    }

    @Test void captureFormPrefillsTheViewAndReusesTheCaptureCommand() {
        var world = mock(World.class);
        when(world.getName()).thenReturn("archive");
        when(player.getEyeLocation()).thenReturn(new Location(world, 1.5, 65.5, -12, 90, -15));
        plugin.captureForm(player);
        var form = ArgumentCaptor.forClass(DialogRequest.class);
        verify(core.dialogs()).open(eq(plugin.host), eq(player), form.capture());
        var request = form.getValue();
        assertEquals(java.util.List.of("archive", "1.5", "65.5", "-12.0", "90.0", "-15.0", "1x1", "fine"),
                request.inputs().stream().map(input -> input.initial()).toList());
        var response = mock(DialogResponseView.class);
        request.inputs().forEach(input -> when(response.getText(input.key())).thenReturn(input.initial().toString()));
        doNothing().when(plugin).capture(any(), any());
        request.buttons().getFirst().action().accept(player, response);
        verify(plugin).capture(eq(player), org.mockito.AdditionalMatchers.aryEq(
                new String[]{"capture", "archive", "1.5", "65.5", "-12.0", "90.0", "-15.0", "1x1", "fine"}));
        when(player.hasPermission("vystormsnapshot.admin")).thenReturn(false);
        assertFalse(request.valid().test(player));
        request.buttons().getFirst().action().accept(player, response);
        verify(plugin, times(1)).capture(any(), any());
    }
}
