package at.esoren.vystormsnapshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Fixed single-map camera for servers running without Core. */
final class LiteMode implements Listener {
    static final String NOTICE = "Running in Lite mode. Install Vystorm Core for menus, settings and more: https://www.spigotmc.org/resources/vystorm-core.139848/";
    private final JavaPlugin plugin;
    private final NamespacedKey key;
    private final Palette palette = new Palette();
    private final PhotoStore store;
    private final PhotoPickup pickup;
    private record Developing(UUID owner, UUID ticket, int map, java.util.concurrent.CompletableFuture<Boolean> saved) {}
    private final java.util.List<Developing> saving = new java.util.ArrayList<>();
    private final ArrayDeque<PhotoJob> jobs = new ArrayDeque<>();
    private BukkitTask worker;
    private volatile BlockTextures textures = BlockTextures.EMPTY;

    LiteMode(JavaPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "camera");
        PhotoStore.Writer writer = (file, bytes) -> {
            var temp = Files.createTempFile(file.getParent(), "snapshot-", ".tmp");
            try {
                Files.write(temp, bytes);
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        };
        store = new PhotoStore(plugin.getDataFolder().toPath().resolve("photos"), writer);
        pickup = new PhotoPickup(plugin.getDataFolder().toPath().resolve("pickup"),
                (file, yaml) -> writer.write(file, yaml.saveToString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    void enable() {
        plugin.getLogger().info(NOTICE);
        var config = plugin.getConfig();
        if (config.getBoolean("block-textures.enabled", true)) {
            var pack = plugin.getDataFolder().toPath().resolve(config.getString("rendering.resource-pack", "textures.zip"));
            if (Files.isRegularFile(pack)) Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    textures = BlockTextures.load(pack);
                } catch (IOException | RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Could not load camera texture pack " + pack, failure);
                }
            });
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        ItemStack camera = new ItemStack(Material.SPYGLASS);
        var meta = camera.getItemMeta();
        meta.setDisplayName("Camera");
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        camera.setItemMeta(meta);
        ShapedRecipe recipe = new ShapedRecipe(key, camera);
        recipe.shape("III", "IGI", "IRI");
        recipe.setIngredient('I', Material.IRON_INGOT);
        recipe.setIngredient('G', Material.GLASS_PANE);
        recipe.setIngredient('R', Material.REDSTONE);
        Bukkit.removeRecipe(key);
        Bukkit.addRecipe(recipe);
        for (Player player : Bukkit.getOnlinePlayers()) player.discoverRecipe(key);
        try {
            for (int id : store.ids()) attach(Bukkit.getMap(id));
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not list saved photos", failure);
        }
    }

    @EventHandler public void join(PlayerJoinEvent event) {
        event.getPlayer().discoverRecipe(key);
        collect(event.getPlayer());
        if (event.getPlayer().isOp()) event.getPlayer().sendMessage(NOTICE);
    }

    @EventHandler public void click(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.LEFT_CLICK_AIR && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || !item.hasItemMeta()
                || !item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE)) return;
        Player player = event.getPlayer();
        event.setCancelled(true);
        if (!player.hasPermission("vystormsnapshot.use")) {
            player.sendMessage("You do not have permission to take photos.");
            return;
        }
        if (jobs.size() >= 3) {
            player.sendMessage("The camera is busy. Try again shortly.");
            return;
        }
        ItemStack paper = new ItemStack(Material.PAPER);
        Location eye = player.getEyeLocation();
        UUID owner = player.getUniqueId();
        UUID ticket;
        if (player.getGameMode() != GameMode.CREATIVE) {
            if (!player.getInventory().containsAtLeast(paper, 1)) { player.sendMessage("You need one sheet of paper for a photo."); return; }
            try { ticket = pickup.reserve(owner, "PAPER", 1); }
            catch (IOException failure) { storageError(player, failure); return; }
            player.getInventory().removeItem(paper);
        } else ticket = null;
        jobs.add(PhotoJob.lite(eye, player, textures, pixels -> deliver(owner, ticket, eye, pixels)));
        if (worker == null) worker = Bukkit.getScheduler().runTaskTimer(plugin, this::work, 1, 1);
    }

    private void work() {
        finishWrites();
        if (!jobs.isEmpty()) try {
            if (jobs.element().step(System.nanoTime() + 5_000_000L, 1024, palette)) jobs.remove();
        } catch (RuntimeException failure) {
            jobs.remove();
            plugin.getLogger().log(Level.WARNING, "Could not finish a photo", failure);
        }
        if (jobs.isEmpty() && saving.isEmpty()) {
            worker.cancel();
            worker = null;
        }
    }

    private void deliver(UUID owner, UUID ticket, Location origin, byte[] pixels) {
        MapView map = Bukkit.createMap(origin.getWorld());
        render(map, new PhotoRenderer(pixels));
        var saved = store.saveLater(map.getId(), pixels, index -> Palette.color((byte) index).getRGB(),
                failure -> plugin.getLogger().log(Level.WARNING, "Could not save photo " + map.getId(), failure));
        saving.add(new Developing(owner, ticket, map.getId(), saved));
    }

    private void finishWrites() {
        var it = saving.iterator();
        while (it.hasNext()) {
            var shot = it.next();
            if (!shot.saved().isDone()) continue;
            it.remove();
            Player player = Bukkit.getPlayer(shot.owner());
            try {
                if (!shot.saved().getNow(false)) throw new IOException("Could not save map " + shot.map());
                pickup.finish(shot.owner(), shot.ticket(), java.util.List.of(shot.map()));
            } catch (IOException failure) {
                pickup.interrupted(shot.ticket());
                storageError(player, failure);
            }
            if (player != null) collect(player);
        }
    }

    private void storageError(Player player, IOException failure) {
        plugin.getLogger().log(Level.WARNING, "Could not complete photo delivery", failure);
        if (player != null) player.sendMessage("Photo storage needs attention. Please contact the server staff.");
    }

    private void collect(Player player) {
        try {
            var claim = pickup.collect(player, this::print);
            if (claim.film() > 0) player.sendMessage("Returned " + claim.film() + " film from interrupted shots.");
            if (claim.remainingFilm() > 0) player.sendMessage("Make room for " + claim.remainingFilm() + " refunded film and join again to collect.");
            if (claim.waiting() > 0) player.sendMessage(claim.waiting() + " prints waiting. Make room and join again to collect.");
        } catch (IOException failure) { storageError(player, failure); }
    }

    private ItemStack print(int id) {
        MapView map = Bukkit.getMap(id);
        if (map == null) return null;
        ItemStack photo = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) photo.getItemMeta();
        meta.setMapView(map);
        meta.setDisplayName("Photo");
        photo.setItemMeta(meta);
        return photo;
    }

    @EventHandler public void mapLoaded(MapInitializeEvent event) { attach(event.getMap()); }

    private void attach(MapView map) {
        if (map == null || !Files.isRegularFile(store.file(map.getId()))) return;
        render(map, new PhotoRenderer(store.later(map.getId(), palette::match,
                failure -> plugin.getLogger().log(Level.WARNING, "Could not read photo " + map.getId(), failure))));
    }

    private static void render(MapView map, PhotoRenderer photo) {
        for (var renderer : java.util.List.copyOf(map.getRenderers())) map.removeRenderer(renderer);
        map.setTrackingPosition(false);
        map.setUnlimitedTracking(false);
        map.setLocked(true);
        map.addRenderer(photo);
    }

    void disable() {
        if (worker != null) worker.cancel();
        jobs.clear();
        Bukkit.removeRecipe(key);
        if (!store.close(30_000)) plugin.getLogger().warning("Some photo writes are still pending.");
        finishWrites();
    }
}
