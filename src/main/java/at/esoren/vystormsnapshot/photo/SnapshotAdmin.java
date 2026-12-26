package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.CapturePosition;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.camera.internal.Style;
import at.esoren.vystormsnapshot.render.PhotoJob;

import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogInput;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.map.MapView;

/** Handles administrative captures and storage maintenance. Server thread only. Internal, not API. */
public final class SnapshotAdmin {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public SnapshotAdmin(SnapshotPlugin plugin) { this.plugin = plugin; }

    boolean mayOpenCapture(Player player) {
        return player.hasPermission("vystormsnapshot.use") && player.hasPermission("vystormsnapshot.admin") && plugin.on(Feature.ADMIN_PHOTOS);
    }

    /** Internal, not API. */
    public void captureForm(Player player) {
        if (!mayOpenCapture(player)) { plugin.language().send(player, "denied"); return; }
        Location eye = player.getEyeLocation();
        List<String> keys = List.of("world", "x", "y", "z", "yaw", "pitch", "format", "quality");
        List<String> defaults = List.of(eye.getWorld().getName(), Double.toString(eye.getX()), Double.toString(eye.getY()),
                Double.toString(eye.getZ()), Float.toString(eye.getYaw()), Float.toString(eye.getPitch()), "1x1", plugin.settings.defaultQuality.id);
        List<DialogInput> inputs = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            inputs.add(DialogInput.text(key, plugin.language().component(player, "commands.snapshot.sub.capture.args." + key))
                    .initial(defaults.get(i)).maxLength(128).build());
        }
        var submit = new DialogButton(plugin.language().component(player, "qol.capture"), (viewer, response) -> {
            if (!mayOpenCapture(viewer)) { plugin.language().send(viewer, "denied"); return; }
            List<String> args = new ArrayList<>(List.of("capture"));
            for (String key : keys) args.add(Objects.requireNonNullElse(response.getText(key), "").strip());
            plugin.capture(viewer, args.toArray(String[]::new));
        });
        plugin.core().dialogs().open(plugin.host, player, new DialogRequest(plugin.language().component(player, "qol.capture"), List.of(), inputs,
                List.of(submit), this::mayOpenCapture, () -> {}));
    }

    /** Console/admin photo from any position, e.g. for spawn boards: {@code capture <world> <x> <y> <z> <yaw> <pitch>}. Internal, not API. */
    public void capture(CommandSender sender, String[] args) {
        if (plugin.off(sender, Feature.ADMIN_PHOTOS)) return;
        if (sender instanceof Player player && !plugin.flags().mayTakePhoto(player)) return;
        if (args.length < 7) { plugin.language().send(sender, "usage-capture"); return; }
        if(plugin.lab.jobs.size() + (plugin.shutter.timerRunning == null ? 0 : plugin.shutter.timerRunning.size()) >= plugin.settings.maxJobs){plugin.language().send(sender,"busy");return;}
        org.bukkit.World world = Bukkit.getWorld(args[1]);
        if (world == null) { plugin.language().send(sender, "unknown-world", "world", args[1]); return; }
        try {
            CapturePosition position = CapturePosition.parse(args);
            Location eye = new Location(world, position.x(), position.y(), position.z(), position.yaw(), position.pitch());
            if(!world.isChunkLoaded(eye.getBlockX()>>4,eye.getBlockZ()>>4)){plugin.language().send(sender,"capture-unloaded");return;}
            int[] size = args.length > 7 ? Format.parse(args[7]) : new int[]{1, 1};
            if (size == null || (args.length > 8 && Quality.parse(args[8]) == null)) {
                plugin.language().send(sender, "capture-options");
                return;
            }
            // 1.23.0: optional quality after the format; admin photos may use any level, the per-photo cap still applies
            Player recipient = args.length > 9 ? Bukkit.getPlayerExact(args[9]) : null;
            if (args.length > 9 && recipient == null) { plugin.language().send(sender, "unknown-player"); return; }
            UUID destination = recipient == null ? null : recipient.getUniqueId();
            Quality wanted = args.length > 8 && Quality.parse(args[8]) != null && plugin.on(Feature.PHOTO_QUALITY) ? Quality.parse(args[8]) : plugin.settings.defaultQuality;
            Quality quality = Quality.fitting(wanted, (long) size[0] * size[1] * Optics.SIZE * Optics.SIZE, plugin.settings.maxSamples);
            // the photo starts on the thread of the camera's place (Folia: it reads the entities there)
            SnapshotThreads.atPlace(plugin, eye, () -> plugin.lab.jobs.add(plugin.lab.dithered(new PhotoJob(eye, null, null, plugin.settings.fov, plugin.settings.distance, size[0], size[1], 0, Style.COLOR,Style.Frame.NONE,plugin.textures.blockTextures,plugin.textures.playerSkins?plugin.textures.assets:null,quality,pixels -> SnapshotThreads.later(plugin, () -> { // the maps are made on the global thread (Folia)
                var writes = new ArrayList<CompletableFuture<Boolean>>();
                List<Integer> ids = new ArrayList<>();
                for (int ty = 0; ty < size[1]; ty++) for (int tx = 0; tx < size[0]; tx++)
                    ids.add(plugin.lab.develop(world, Format.tile(pixels, size[0] * Optics.SIZE, tx, ty), writes).getId());
                plugin.lab.saving.add(new PhotoLab.Saving(writes, ok -> {
                    if (!ok) { plugin.language().send(sender, "storage-error"); return; }
                    if (destination != null) {
                        try { plugin.pickup().finish(destination, null, ids); }
                        catch (IOException failure) { plugin.lab.pickupError(null, failure); plugin.language().send(sender, "storage-error"); return; }
                        Player online = Bukkit.getPlayer(destination);
                        if (online != null) SnapshotThreads.onThread(plugin, online, () -> plugin.lab.collectPrints(online));
                    }
                    plugin.language().send(sender, "captured", "id", ids.getFirst(), "ids", String.join(", ", ids.stream().map(Object::toString).toList()));
                }));
            })))));
        } catch (NumberFormatException wrong) {
            plugin.language().send(sender, "usage-capture");
        }
    }

    /** Internal, not API. */
    public void reload(CommandSender sender) {
        String problem = plugin.load();
        // skins that failed are asked again at once, cached ones fetched again (a player may have changed theirs)
        if (plugin.textures.playerSkins && plugin.textures.assets != null) plugin.textures.assets.refresh(Bukkit.getOnlinePlayers());
        if (problem != null) plugin.language().send(sender, "config-error", "problem", problem);
        else plugin.language().send(sender, "reloaded");
    }

    /** Internal, not API. */
    public void repair(CommandSender sender, String target, String id) {
        try {
            switch (target.toLowerCase(Locale.ROOT)) {
                case "album" -> plugin.album().reloadRepaired(plugin.core().data().yaml());
                case "gallery" -> plugin.gallery().reloadRepaired(plugin.core().data().yaml());
                case "map" -> {
                    int map = Integer.parseInt(id);
                    MapView view = Bukkit.getMap(map);
                    if (view == null || !java.nio.file.Files.isRegularFile(plugin.store().file(map))) { plugin.language().send(sender, "missing-tile", "map", map); return; }
                    plugin.lab.attached.remove(map);
                    plugin.lab.attach(view);
                }
                default -> { sender.sendMessage("/snapshot reload album|gallery|map ID"); return; }
            }
            plugin.language().send(sender, "reloaded");
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException | IllegalArgumentException invalid) {
            // a YAML error already reads "line L, column C: problem" (Core's strict load); other failures name the bad row
            plugin.language().send(sender, "config-error", "problem",
                    String.valueOf(invalid.getMessage()).strip().replaceFirst("^[\\w.$]+(Exception|Error):\\s*", ""));
        }
    }

    /** Internal, not API. */
    public void storage(CommandSender sender, String rawMap, String action) {
        if (rawMap == null) {
            if (!plugin.textures.assets.background(() -> {
                try {
                    var ids = plugin.store().ids();
                    long bytes = 0;
                    for (int id : ids) bytes += java.nio.file.Files.size(plugin.store().file(id));
                    long total = bytes;
                    SnapshotThreads.later(plugin, () -> plugin.language().send(sender, "storage-summary", "maps", ids.size(), "bytes", total));
                } catch (IOException failure) {
                    SnapshotThreads.later(plugin, () -> plugin.language().send(sender, "storage-error"));
                }
            })) plugin.language().send(sender, "busy");
            return;
        }
        int map;
        try { map = Integer.parseInt(rawMap); }
        catch (NumberFormatException invalid) { plugin.language().send(sender, "missing-tile", "map", rawMap); return; }
        if (!java.nio.file.Files.isRegularFile(plugin.store().file(map))) { plugin.language().send(sender, "missing-tile", "map", map); return; }
        List<Integer> ids = plugin.album().set(map);
        int first = ids.getFirst();
        boolean exhibited = plugin.gallery().shown(first);
        boolean entered = plugin.contest().entries().stream().anyMatch(e -> e.map == first);
        var albums = plugin.collections().data.referencing(ids);
        String details = plugin.language().plain(sender, "archive-preview", "maps", ids, "gallery", exhibited ? "✓" : "✗",
                "contest", entered ? "✓" : "✗", "albums", albums);
        if (!"archive".equalsIgnoreCase(action)) { sender.sendMessage(details); return; }
        Runnable archive = () -> {
            if (!sender.hasPermission("vystormsnapshot.admin")) return;
            try { plugin.store().archive(ids); plugin.language().send(sender, "archived", "maps", ids); }
            catch (IOException failure) { plugin.host.getLogger().log(Level.WARNING, "Could not archive maps " + ids, failure); plugin.language().send(sender, "storage-error"); }
        };
        if (sender instanceof Player p) plugin.core().dialogs().confirm(plugin.host, p, plugin.language().ref("preview-photo"), details, archive, () -> {}, who -> who.hasPermission("vystormsnapshot.admin"));
        else archive.run();
    }

    /** {@code /snapshot give [player]}: a camera for the player (default: the sender). Internal, not API. */
    public void give(CommandSender sender, String name) {
        if (plugin.off(sender, Feature.ADMIN_PHOTOS)) return;
        Player target = name != null ? Bukkit.getPlayerExact(name) : sender instanceof Player self ? self : null;
        if (target == null) { plugin.language().send(sender, "unknown-player"); return; }
        if (!target.getInventory().addItem(plugin.camera(target)).isEmpty()) { plugin.language().send(sender, "camera-full", "player", target.getName()); return; }
        plugin.language().send(sender, "given", "player", target.getName());
    }

    /** Internal, not API. */
    public List<String> worldNames() {
        List<String> out = new ArrayList<>();
        for (org.bukkit.World world : Bukkit.getWorlds()) out.add(world.getName());
        return out;
    }
}
