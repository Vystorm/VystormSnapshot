package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.SnapshotPlugin;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Routes work to the owning server thread. Any thread. Internal, not API. */
public final class SnapshotThreads {
    private SnapshotThreads() {}

    /** Work about a player or entity on its thread: inline when already there (always on Paper) or without tasks (tests). */
    static boolean onThread(SnapshotPlugin plugin, org.bukkit.entity.Entity entity, Runnable work) {
        var group = plugin == null ? null : plugin.tasks();
        if (group == null) { work.run(); return true; }
        return group.runFor(entity, work);
    }

    /** Work for a player one tick later on his thread (menus open after the click event); inline without tasks (tests). Internal, not API. */
    public static void nextTick(SnapshotPlugin plugin, Player player, Runnable work) {
        var group = plugin == null ? null : plugin.tasks();
        if (group == null) { work.run(); return; }
        group.entity(player, work);
    }

    /** Work on the global thread (Folia) or the main thread one tick later; inline without tasks (tests). */
    static void later(SnapshotPlugin plugin, Runnable work) {
        var group = plugin == null ? null : plugin.tasks();
        if (group == null) { work.run(); return; }
        group.now(work);
    }

    /** Work about a place on the thread that owns it (Folia), else right here. */
    static void atPlace(SnapshotPlugin plugin, Location at, Runnable work) {
        var group = plugin == null ? null : plugin.tasks();
        if (group == null || owns(at)) work.run();
        else group.region(at, work);
    }

    /** Whether this thread may touch the place: always on Paper, on Folia only the thread of its region. */
    static boolean owns(Location at) { return !Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded() || Vystorm.vystorm_core.schedule.TaskGroup.owns(at); }

    /** Every online player, on Folia each on his own thread (not while disabling). */
    static void eachPlayer(SnapshotPlugin plugin, java.util.function.Consumer<Player> work) {
        var group = plugin == null ? null : plugin.tasks();
        if (group != null && Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded()) {
            if (plugin.host.isEnabled()) group.eachPlayer(work);
            return;
        }
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) work.accept(player);
    }
}
