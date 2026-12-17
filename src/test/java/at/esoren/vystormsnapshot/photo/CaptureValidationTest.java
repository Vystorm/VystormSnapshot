package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.SnapshotFlags;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.TestCore;
import at.esoren.vystormsnapshot.render.PhotoJob;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import Vystorm.vystorm_core.lang.Lang;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;

/** Exercises capture validation behaviour. Any thread. */
class CaptureValidationTest {
    private static void field(Object target,String name,Object value) throws Exception {
        var f=SnapshotPlugin.class.getDeclaredField(name);f.setAccessible(true);f.set(target,value);
    }
    @Test void unloadedAndNonFiniteConsolePositionsDoNotQueuePhotos() throws Exception {
        var plugin=TestCore.snapshot(CALLS_REAL_METHODS);var lang=mock(Lang.class);
        var sender=mock(CommandSender.class);var world=mock(World.class);var jobs=new ArrayList<PhotoJob>();
        field(plugin,"lang",lang);plugin.lab.jobs = jobs;plugin.settings.maxJobs = 3;
        try(var bukkit=mockStatic(Bukkit.class)) {
            bukkit.when(()->Bukkit.getWorld("test")).thenReturn(world);
            plugin.capture(sender,new String[]{"capture","test","0","64","0","0","0"});
            verify(lang).send(sender,"capture-unloaded");
            plugin.capture(sender,new String[]{"capture","test","NaN","64","0","0","0"});
            verify(lang).send(sender,"usage-capture");
            assertTrue(jobs.isEmpty());
            plugin.settings.maxJobs = 1;jobs.add(mock(PhotoJob.class));
            plugin.capture(sender,new String[]{"capture","test","0","64","0","0","0"});
            verify(lang).send(sender,"busy");assertEquals(1,jobs.size());
        }
    }

    @Test void deniedPlayerCaptureDoesNotLookUpTheRemoteWorldOrQueueAPhoto() throws Exception {
        var plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        var player = mock(org.bukkit.entity.Player.class);
        var flags = mock(SnapshotFlags.class);
        var jobs = new ArrayList<PhotoJob>();
        field(plugin, "flags", flags);
        plugin.lab.jobs = jobs;
        plugin.settings.maxJobs = 3;
        try (var bukkit = mockStatic(Bukkit.class)) {
            plugin.capture(player, new String[]{"capture", "remote", "0", "64", "0", "0", "0"});
            verify(flags).mayTakePhoto(player);
            bukkit.verifyNoInteractions();
            assertTrue(jobs.isEmpty());
        }
    }
}
