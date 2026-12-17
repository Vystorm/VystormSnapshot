package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotFlags;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.camera.internal.Style;
import at.esoren.vystormsnapshot.photo.storage.YamlCheck;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;

/** Reads and applies live camera and gallery settings. Server thread only. Internal, not API. */
public final class SnapshotSettings {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public SnapshotSettings(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public boolean galleryPrints() { return galleryPrints; }
    /** Internal, not API. */
    public int galleryMax() { return galleryMax; }
    /** Internal, not API. */
    public boolean galleryEnabled() { return galleryEnabled; }
    /** Internal, not API. */
    public long cooldownMillis() { return cooldownMillis; }

    Material cameraMaterial = Material.SPYGLASS;
    boolean leftClick = true;
    Material film = Material.PAPER;
    double fov = 70, distance = 96;
    int rowsPerTick = 8, maxJobs = 3;
    long cooldownMillis = 5000;
    double zoomFov = 30, flashRange = 16;
    boolean selfie = true, showLocation = true;
    List<String> formats = List.of("1x1", "2x1", "2x2", "3x2");

    // 1.23.0 photo quality: choices, the level of cameras without one, worst-case samples per photo, main-thread budget
    List<Quality> qualities = List.of(Quality.FINE);
    Quality defaultQuality = Quality.FINE;
    long maxSamples = 1_048_576;
    double tickBudgetMs = 5;
    boolean dithering = true;
    /** Formats with more maps than this need vystormsnapshot.format.large. */
    int maxMapsWithoutPermission = 16;

    List<Integer> timers = List.of(0, 3, 10);

    List<Style> styles = List.of(Style.values());
    List<Style.Frame> frames = List.of(Style.Frame.values());
    boolean menuKey = true;

    boolean galleryEnabled = true, galleryPrints = true;
    int galleryMax = 20;
    int captionMax = 80;

    /**
     * Start and reload read config.yml through here. A file with a YAML error is never saved over: it is reported and
     * left as it is (jar defaults at start, the last good settings on a reload). Returns the problem or null.
     */
    static String readConfig(org.bukkit.plugin.java.JavaPlugin plugin, boolean reload) {
        String problem = YamlCheck.readConfig(plugin, reload);
        if (problem == null && captionDefaults(plugin.getConfig())) plugin.saveConfig();
        return problem;
    }

    /** True once config.yml was applied; a later broken file then keeps these settings. */
    boolean configLoaded;

    /** Internal, not API. */
    public String load() {
        String problem = readConfig(plugin.host, configLoaded);
        if (problem != null && configLoaded) return problem;
        configLoaded = true;
        Feature.Switches before = plugin.switches();
        plugin.switches(Feature.Switches.read(plugin.host.getConfig()));
        if (before != null && before.on(Feature.TUTORIAL) != plugin.switches().on(Feature.TUTORIAL)) {
            if (plugin.switches().on(Feature.TUTORIAL)) plugin.registerTutorial();
            else try { plugin.core().gui().unregisterMenu(plugin.host, "tutorial"); }
            catch (NoSuchMethodError olderCore) { plugin.host.getLogger().info("Restart to hide the tutorial on this Core version."); }
        }
        plugin.textures.loadTextures();
        captionMax = Math.clamp(plugin.host.getConfig().getInt("captions.max-length", 80), 1, 200);
        if (plugin.language() != null) {
            plugin.language().reload();
            plugin.flags(SnapshotFlags.register(plugin.core(), plugin.host, plugin.language()));
        }
        String cameraName = plugin.host.getConfig().getString("camera.material", "SPYGLASS");
        Material material = plugin.core().compat().server().material(cameraName, null);
        if ((material == null || !material.isItem()) && !cameraName.equalsIgnoreCase("SPYGLASS"))
            plugin.host.getLogger().warning("camera.material=" + cameraName + " is unavailable; using SPYGLASS.");
        cameraMaterial = material == null || !material.isItem() ? Material.SPYGLASS : material;
        leftClick = !"right-click".equalsIgnoreCase(plugin.host.getConfig().getString("camera.trigger", "left-click"));
        String trigger = plugin.host.getConfig().getString("camera.trigger", "left-click");
        if (!List.of("left-click", "right-click").contains(trigger.toLowerCase(Locale.ROOT))) plugin.host.getLogger().warning("camera.trigger=" + trigger + " is invalid; using left-click.");
        String filmName = plugin.host.getConfig().getString("film", "PAPER");
        // film-cost.enabled off: photos are free, whatever film says
        film = !plugin.on(Feature.FILM) || "none".equalsIgnoreCase(filmName) ? null : plugin.core().compat().server().material(filmName, null);
        if (plugin.on(Feature.FILM) && !"none".equalsIgnoreCase(filmName) && (film == null || !film.isItem())) {
            if (!filmName.equalsIgnoreCase("PAPER")) plugin.host.getLogger().warning("film=" + filmName + " is unavailable; using PAPER.");
            film = Material.PAPER;
        }
        fov = Math.clamp(plugin.host.getConfig().getDouble("field-of-view", 70), 20, 120);
        distance = Math.clamp(plugin.host.getConfig().getDouble("view-distance", 96), 16, 256);
        rowsPerTick = Math.clamp(plugin.host.getConfig().getInt("rows-per-tick", 8), 1, 128);
        maxJobs = Math.clamp(plugin.host.getConfig().getInt("max-parallel-photos", 3), 1, 32);
        cooldownMillis = Math.max(0, plugin.host.getConfig().getInt("cooldown-seconds", 5)) * 1000L;
        zoomFov = Math.clamp(plugin.host.getConfig().getDouble("zoom-field-of-view", 30), 5, 120);
        flashRange = plugin.on(Feature.FLASH) ? Math.clamp(plugin.host.getConfig().getDouble("flash.range", 16), 2, 64) : 0;
        selfie = plugin.on(Feature.SELFIE);
        showLocation = plugin.on(Feature.SHOW_LOCATION);
        if (plugin.album() != null) plugin.album().showLocation = showLocation;
        List<String> wanted = new ArrayList<>();
        for (String format : plugin.host.getConfig().getStringList("formats")) if (Format.parse(format) != null) wanted.add(format.toLowerCase(Locale.ROOT));
        formats = wanted.isEmpty() || !plugin.on(Feature.BIG_PHOTOS) ? List.of("1x1") : List.copyOf(wanted);
        maxMapsWithoutPermission = Math.clamp(plugin.host.getConfig().getInt("big-photos.max-maps", 16), 1, 64);
        // photo-quality.enabled off: every photo in normal quality, exactly as before 1.23.0
        qualities = plugin.on(Feature.PHOTO_QUALITY) ? Quality.list(plugin.host.getConfig().isList("photo-quality.levels")
                ? plugin.host.getConfig().getStringList("photo-quality.levels") : List.of("normal", "fine", "finer", "finest")) : List.of(Quality.NORMAL);
        Quality configured = Quality.parse(plugin.host.getConfig().getString("photo-quality.default", "fine"));
        defaultQuality = configured != null && qualities.contains(configured) ? configured : qualities.getFirst();
        maxSamples = Math.clamp(plugin.host.getConfig().getLong("photo-quality.max-samples-per-photo", 1_048_576L), 16_384L, 67_108_864L);
        tickBudgetMs = Math.clamp(plugin.host.getConfig().getDouble("render-milliseconds-per-tick", 5), 0.5, 40);
        dithering = plugin.host.getConfig().getBoolean("photo-quality.dithering", false);
        menuKey = plugin.on(Feature.MENU_KEY) && plugin.on(Feature.CAMERA_MENU);
        List<Style> wantedStyles = new ArrayList<>();
        for (String name : plugin.host.getConfig().getStringList("styles")) {
            Style style = Style.parse(name);
            if (style != null && !wantedStyles.contains(style)) wantedStyles.add(style);
        }
        styles = wantedStyles.isEmpty() || !plugin.on(Feature.STYLES) ? List.of(Style.COLOR) : List.copyOf(wantedStyles);
        List<Style.Frame> wantedFrames = new ArrayList<>();
        for (String name : plugin.host.getConfig().getStringList("frames")) {
            Style.Frame frame = Style.Frame.parse(name);
            if (frame != null && !wantedFrames.contains(frame)) wantedFrames.add(frame);
        }
        frames = wantedFrames.isEmpty() || !plugin.on(Feature.FRAMES) ? List.of(Style.Frame.NONE) : List.copyOf(wantedFrames);
        timers = plugin.on(Feature.TIMER) ? Format.timers(plugin.host.getConfig().isList("timers") ? plugin.host.getConfig().getIntegerList("timers") : List.of(0, 3, 10)) : List.of(0);
        if (timers.size() > 3 || formats.size() > 18) plugin.host.getLogger().warning("The chest camera menu shows only the first 3 timers and 18 formats.");
        galleryEnabled = plugin.on(Feature.GALLERY);
        galleryPrints = plugin.on(Feature.PRINTS);
        galleryMax = Math.max(0, plugin.host.getConfig().getInt("gallery.max-per-player", 20));
        Bukkit.removeRecipe(plugin.recipeKey());
        if (plugin.on(Feature.CRAFTABLE)) {
            ShapedRecipe recipe = new ShapedRecipe(plugin.recipeKey(), plugin.camera(null));
            recipe.shape("III", "IGI", "IRI");
            recipe.setIngredient('I', Material.IRON_INGOT);
            recipe.setIngredient('G', Material.GLASS_PANE);
            recipe.setIngredient('R', Material.REDSTONE);
            Bukkit.addRecipe(recipe);
            NamespacedKey discovered = plugin.recipeKey();
            SnapshotThreads.eachPlayer(plugin, player -> player.discoverRecipe(discovered));
        }
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null) SnapshotThreads.eachPlayer(plugin, online -> {
            ItemStack held = online.getInventory().getItemInMainHand();
            if (plugin.isCamera(held)) plugin.cameras.describe(held, online);
        });
        if (before != null && !before.equals(plugin.switches())) {
            try { plugin.core().command().refresh(); }
            catch (RuntimeException failure) { plugin.host.getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
        plugin.applyRankings();
        return problem;
    }

    static boolean captionDefaults(org.bukkit.configuration.file.FileConfiguration config) {
        if (config.contains("captions.max-length", true)) return false;
        config.set("captions.max-length", 80);
        return true;
    }
}
