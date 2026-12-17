package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.render.PhotoJob;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

/** Checks shutter requests and schedules timed photographs. Server thread only. Internal, not API. */
public final class Shutter {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public Shutter(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public Long lastShot(UUID player) { return lastShot.get(player); }

    final Map<UUID, Long> lastShot = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, String> formatWarnings = new java.util.concurrent.ConcurrentHashMap<>();

    final Map<UUID, Object> timerRunning = new java.util.concurrent.ConcurrentHashMap<>();

    /** Internal, not API. */
    public void shoot(Player player) {
        shoot(player, false);
    }

    private void shoot(Player player, boolean acceptsTemporary) {
        if (!player.hasPermission("vystormsnapshot.use")) { plugin.language().send(player, "denied"); return; }
        boolean queued; // the queue is shared by the players' threads (Folia)
        synchronized (plugin.lab.queue) { queued = plugin.lab.queue.remove(player.getUniqueId()) != null; }
        if (queued || timerRunning.remove(player.getUniqueId()) != null) {
            plugin.preference(player, "timer-pending", false, false);
            plugin.language().send(player, "timer-cancelled");
            lastShot.remove(player.getUniqueId());
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastShot.get(player.getUniqueId());
        if (last != null && now - last < plugin.settings.cooldownMillis) {
            plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "cooldown", "seconds", Long.toString((plugin.settings.cooldownMillis - (now - last) + 999) / 1000)));
            return;
        }
        if (plugin.lab.jobs.size() + timerRunning.size() >= plugin.settings.maxJobs) {
            int position;
            synchronized (plugin.lab.queue) {
                position = plugin.lab.queue.size() >= plugin.settings.maxJobs * 4 ? -1 : 0;
                if (position == 0) { plugin.lab.queue.put(player.getUniqueId(), player.getWorld().getUID()); position = plugin.lab.queue.size(); }
            }
            if (position < 0) { plugin.language().send(player, "busy"); return; }
            plugin.language().send(player, "photo-queued", "position", position);
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        String effective = plugin.effectiveFormat(player, held);
        String requested = plugin.formatOf(held);
        if (!effective.equals(requested) && !requested.equals(formatWarnings.put(player.getUniqueId(), requested))) {
            plugin.cameras.describe(held, player);
            plugin.language().send(player, "format-fallback", "format", effective);
            return;
        }
        if (effective.equals(requested)) formatWarnings.remove(player.getUniqueId());
        int[] format = Format.parse(effective);
        int cost = format[0] * format[1];
        boolean free = plugin.settings.film == null || player.getGameMode() == GameMode.CREATIVE;
        if (!free && !player.getInventory().containsAtLeast(new ItemStack(plugin.settings.film), cost)) {
            plugin.cameras.shortage(player, cost);
            return;
        }
        if (!plugin.on(Feature.SAVED_PHOTOS) && !acceptsTemporary && !free) {
            plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("photo-name"), plugin.language().plain(player, "temporary-photo"),
                    () -> {
                        if (plugin.isCamera(player.getInventory().getItemInMainHand()) && plugin.flags().mayTakePhoto(player)) shoot(player, true);
                    }, () -> {}, who -> who.isOnline() && plugin.on(Feature.CAMERA));
            return;
        }
        lastShot.put(player.getUniqueId(), now);
        int timer = plugin.timerOf(player.getInventory().getItemInMainHand());
        if (timer > 0) { startTimer(player, timer, format); return; }
        capture(player, player.getEyeLocation(), player.getInventory().getItemInMainHand(), format, false);
    }

    /**
     * Self-timer: the camera stays where the player clicked, counts down (ticks and action bar) and then takes the
     * photo from there, with the photographer in the picture if they stepped in front of it.
     */
    private void startTimer(Player player, int seconds, int[] format) {
        UUID id = player.getUniqueId();
        Location eye = player.getEyeLocation();
        ItemStack camera = player.getInventory().getItemInMainHand().clone();
        Object reservation = new Object();
        timerRunning.put(id, reservation);
        plugin.preference(player, "timer-pending", true, false);
        int[] left = {seconds};
        plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, "timer-countdown", "seconds", Integer.toString(left[0])));
        player.playSound(eye, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.6f);
        org.bukkit.scheduler.BukkitTask[] handle = new org.bukkit.scheduler.BukkitTask[1];
        // on the player's thread (Folia); stops by itself when the player leaves
        handle[0] = plugin.tasks().entityTimer(player, 20L, 20L, () -> {
            org.bukkit.scheduler.BukkitTask task = handle[0];
            if (timerRunning.get(id) != reservation) { task.cancel(); return; }
            left[0]--;
            Player now = Bukkit.getPlayer(id);
            if (now == null || !now.getWorld().equals(eye.getWorld())) {
                timerRunning.remove(id);
                task.cancel();
                if (now != null) { plugin.preference(now, "timer-pending", false, false); plugin.language().send(now, "timer-cancelled"); }
                return;
            }
            if (left[0] > 0) {
                plugin.core().compat().platform().sendActionBar(now, plugin.language().component(now, "timer-countdown", "seconds", Integer.toString(left[0])));
                now.playSound(eye, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, left[0] <= 2 ? 2.0f : 1.6f);
                return;
            }
            timerRunning.remove(id);
            task.cancel();
            plugin.preference(now, "timer-pending", false, false);
            if (!plugin.on(Feature.CAMERA) || !now.hasPermission("vystormsnapshot.use") || !plugin.flags().mayTakePhoto(now)) { plugin.language().send(now, "timer-cancelled"); return; }
            capture(now, eye, camera, format, true);
        });
    }

    /** Takes the photo from {@code eye} with the settings of {@code camera}; {@code timed} keeps the photographer in it. */
    private void capture(Player player, Location eye, ItemStack camera, int[] format, boolean timed) {
        int cost = format[0] * format[1];
        UUID ticket;
        if (plugin.settings.film != null && player.getGameMode() != GameMode.CREATIVE) {
            ItemStack payment = new ItemStack(plugin.settings.film, cost);
            if (!player.getInventory().containsAtLeast(payment, cost)) { plugin.cameras.shortage(player, cost); return; }
            try { ticket = plugin.pickup().reserve(player.getUniqueId(), plugin.settings.film.name(), cost); }
            catch (IOException failure) { plugin.lab.pickupError(player, failure); return; }
            player.getInventory().removeItem(payment);
        } else ticket = null;
        // telephoto while looking through the spyglass
        boolean zoomed = false;
        if (!timed && plugin.on(Feature.TELEPHOTO)) {
            try {
                var active = player.getItemInUse();
                zoomed = player.isHandRaised() && active != null && active.getType() == Material.SPYGLASS;
            } catch (LinkageError olderApi) { zoomed = false; }
        }
        double angle = zoomed ? plugin.settings.zoomFov : plugin.settings.fov;
        // selfie: sneaking turns the camera around, three blocks in front of the face
        boolean turned = !timed && plugin.settings.selfie && (plugin.preference(player, "selfie-mode", false) || (player.isSneaking() && plugin.preference(player, "sneak-selfie", true)));
        var cameraAt = eye.clone();
        if (turned) {
            cameraAt = Format.selfie(eye);
        }
        // Folia: a self-timer camera the player walked far away from is in another region; it is not read or heard there
        boolean here = SnapshotThreads.owns(eye);
        boolean dark = here && eye.getBlock().getLightLevel() < 8;
        double flashUsed = dark ? plugin.settings.flashRange : 0;
        if (plugin.on(Feature.SHUTTER_SOUND)) {
            if (here) eye.getWorld().playSound(eye, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.8f, 1.8f);
            else player.playSound(player.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.8f, 1.8f);
        }
        var flash = eye.clone().add(eye.getDirection().multiply(0.6));
        if (flashUsed > 0) try { eye.getWorld().spawnParticle(Particle.FLASH, flash, 1, 0, 0, 0, 0, org.bukkit.Color.WHITE); }
        catch (IllegalArgumentException noColour) { eye.getWorld().spawnParticle(Particle.FLASH, flash, 1, 0, 0, 0, 0); }
        UUID photographer = player.getUniqueId();
        String name = player.getName();
        String world = eye.getWorld().getName();
        String where = plugin.settings.showLocation ? eye.getBlockX() + " " + eye.getBlockY() + " " + eye.getBlockZ() + " · " + Format.facing(eye.getYaw()) : "";
        int tilesX = format[0], tilesY = format[1];
        Quality chosen = plugin.qualityOf(camera);
        Quality quality = Quality.fitting(chosen, (long) tilesX * tilesY * Optics.SIZE * Optics.SIZE, plugin.settings.maxSamples);
        PhotoJob job = plugin.lab.dithered(new PhotoJob(cameraAt, turned || timed ? null : player, player, angle, plugin.settings.distance, tilesX, tilesY, flashUsed, plugin.styleOf(camera), plugin.frameOf(camera),
                plugin.textures.blockTextures,plugin.textures.playerSkins?plugin.textures.assets:null, quality,
                pixels -> SnapshotThreads.later(plugin, () -> plugin.lab.deliver(ticket, photographer, name, world, where, pixels, tilesX, tilesY))));
        plugin.lab.jobs.add(job);
        plugin.lab.developingPlayers.put(job, photographer);
        plugin.core().compat().platform().sendActionBar(player, quality == chosen ? plugin.language().component(player, "developing")
                : plugin.language().component(player, "developing-lowered", "quality", plugin.language().plain(player, "quality-" + quality.id)));
        plugin.textureHint(player);
    }
}
