package at.esoren.vystormsnapshot;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core._uiMethods.admin.AdminAction;
import Vystorm.vystorm_core._uiMethods.admin.AdminModule;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogInput;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Vystorm Snapshot: a craftable camera that turns what you see into a map. Photos render a few rows per tick, are
 * stored as PNG files and survive restarts; the photo item works in item frames like any map.
 */
public final class SnapshotPlugin implements Listener {
    final JavaPlugin host;

    SnapshotPlugin(JavaPlugin host) { this.host = host; }

    private Lang lang;
    private SnapshotFlags flags;
    private SnapshotPanels panelMenus;
    private PhotoStore store;
    private final Palette palette = new Palette();
    private NamespacedKey cameraKey, recipeKey;
    // Photos are started on the players' threads and developed on the threads of their places (Folia): concurrent
    private List<PhotoJob> jobs = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.LinkedHashMap<UUID, UUID> queue = new java.util.LinkedHashMap<>();
    private record Saving(List<CompletableFuture<Boolean>> writes, java.util.function.Consumer<Boolean> finish) {}
    private final List<Saving> saving = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Map<PhotoJob, UUID> developingPlayers = new java.util.concurrent.ConcurrentHashMap<>();
    /** Folia: photos whose next step is running on their region's thread. */
    private final java.util.Set<PhotoJob> stepping = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastShot = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, String> formatWarnings = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<Integer, Boolean> attached = new java.util.concurrent.ConcurrentHashMap<>();
    /** Core tasks of the plugin (null in tests that build the plugin by hand: work then runs right away). */
    private Vystorm.vystorm_core.schedule.TaskGroup tasks;

    // ---- threads (Folia: one thread per region) ----

    /** Work about a player or entity on its thread: inline when already there (always on Paper) or without tasks (tests). */
    static boolean onThread(SnapshotPlugin plugin, org.bukkit.entity.Entity entity, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return true; }
        return group.runFor(entity, work);
    }

    /** Work for a player one tick later on his thread (menus open after the click event); inline without tasks (tests). */
    static void nextTick(SnapshotPlugin plugin, Player player, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return; }
        group.entity(player, work);
    }

    /** Work on the global thread (Folia) or the main thread one tick later; inline without tasks (tests). */
    static void later(SnapshotPlugin plugin, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return; }
        group.now(work);
    }

    /** Work about a place on the thread that owns it (Folia), else right here. */
    static void atPlace(SnapshotPlugin plugin, Location at, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null || owns(at)) work.run();
        else group.region(at, work);
    }

    /** Whether this thread may touch the place: always on Paper, on Folia only the thread of its region. */
    static boolean owns(Location at) { return !Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded() || Vystorm.vystorm_core.schedule.TaskGroup.owns(at); }

    /** Every online player, on Folia each on his own thread (not while disabling). */
    static void eachPlayer(SnapshotPlugin plugin, java.util.function.Consumer<Player> work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group != null && Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded()) {
            if (plugin.host.isEnabled()) group.eachPlayer(work);
            return;
        }
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) work.accept(player);
    }
    private BukkitTask worker;
    private BukkitTask gallerySaver;
    private Material cameraMaterial = Material.SPYGLASS;
    private boolean leftClick = true;
    private Material film = Material.PAPER;
    private double fov = 70, distance = 96;
    private int rowsPerTick = 8, maxJobs = 3;
    private long cooldownMillis = 5000;
    private double zoomFov = 30, flashRange = 16;
    private boolean selfie = true, showLocation = true;
    private List<String> formats = List.of("1x1", "2x1", "2x2", "3x2");
    private NamespacedKey formatKey;
    /** The Core hub; set first thing in onEnable. */
    private API core;
    private Album album;
    private Postcards postcards;
    private PhotoPickup pickup;
    private CollectionsMenu collections;
    private NamespacedKey styleKey, frameKey, timerKey, qualityKey;
    // 1.23.0 photo quality: choices, the level of cameras without one, worst-case samples per photo, main-thread budget
    private List<Quality> qualities = List.of(Quality.FINE);
    private Quality defaultQuality = Quality.FINE;
    private long maxSamples = 1_048_576;
    private double tickBudgetMs = 5;
    private boolean dithering = true;
    /** Formats with more maps than this need vystormsnapshot.format.large. */
    private int maxMapsWithoutPermission = 16;
    /** The last finished photos for /snapshot status, newest first: format, quality, rays, milliseconds, ticks, seconds. */
    private final java.util.Deque<String[]> recentRenders = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private List<Integer> timers = List.of(0, 3, 10);
    private final Map<UUID, Object> timerRunning = new java.util.concurrent.ConcurrentHashMap<>();
    private List<Style> styles = List.of(Style.values());
    private List<Style.Frame> frames = List.of(Style.Frame.values());
    private boolean menuKey = true;
    private Gallery gallery;
    private final Map<Integer, Integer> pendingLikes = new java.util.concurrent.ConcurrentHashMap<>();
    private PhotoContest contest;
    private final Map<String, Long> pendingContestEnds = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean galleryEnabled = true, galleryPrints = true;
    private int galleryMax = 20;
    private int captionMax = 80;
    private SkinCache assets;
    /** The opt-in download of the block textures from Mojang (rendering.vanilla-textures). */
    private VanillaTextures vanilla;
    private volatile BlockTextures blockTextures = BlockTextures.EMPTY;
    private volatile long assetGeneration;
    private boolean playerSkins = true;
    /** Every feature switch as read in load(); null (= every feature at its default) until then and in tests that build the plugin by hand. */
    private Feature.Switches switches;

    /** Whether a feature (and camera.enabled) is on; static so menus and mocked plugins in tests read the real field. */
    static boolean enabled(SnapshotPlugin plugin, Feature feature) {
        Feature.Switches current = plugin == null ? null : plugin.switches;
        return current == null ? feature.defaultOn : current.on(feature);
    }

    private boolean on(Feature feature) { return enabled(this, feature); }

    /** True (and the shared off message sent) when one of the features is switched off. */
    private boolean off(CommandSender sender, Feature... features) {
        for (Feature feature : features) {
            if (on(feature)) continue;
            lang.send(sender, "feature-off");
            return true;
        }
        return false;
    }

    /** True (and the switch named) when a feature this one depends on is switched off. */
    private boolean needs(CommandSender sender, Feature needed) {
        if (on(needed)) return false;
        lang.send(sender, "feature-needs", "switch", needed.path, "name", lang.plain(sender, needed.label()));
        return true;
    }

    public void onEnable() {
        core = CoreApi.api().orElseThrow();

        core.admin().updates().spigot(host, 140051);
        cameraKey = new NamespacedKey(host, "camera");
        recipeKey = new NamespacedKey(host, "camera");
        formatKey = new NamespacedKey(host, "format");
        styleKey = new NamespacedKey(host, "style");
        frameKey = new NamespacedKey(host, "frame");
        timerKey = new NamespacedKey(host, "timer");
        qualityKey = new NamespacedKey(host, "quality");
        store = new PhotoStore(host.getDataFolder().toPath().resolve("photos"), core.data().files()::write);
        album = new Album(host.getDataFolder().toPath().resolve("photos").resolve("album.yml"), host.getLogger(), core.data().files(), core.compat().platform());
        pickup = new PhotoPickup(host.getDataFolder().toPath().resolve("pickup"), core.data().files()::write);
        postcards = new Postcards(host.getDataFolder().toPath().resolve("postcards.yml"), core.data().files());
        gallery = new Gallery(host.getDataFolder().toPath().resolve("photos").resolve("gallery.yml"), host.getLogger(), core.data().files(), core.compat().platform());
        contest = new PhotoContest(host.getDataFolder().toPath().resolve("photos").resolve("contest.yml"), core.data().files());
        tasks = core.tasks().of(host, "snapshot");
        host.saveDefaultConfig();
        lang = core.lang().register(host);
        registerTutorial();
        collections = new CollectionsMenu(this, core, new PhotoCollections(host.getDataFolder().toPath().resolve("photos/collections.yml"), host.getLogger(), core.data().files()), lang);
        assets=new SkinCache(core.compat().platform(), host.getLogger());
        vanilla = new VanillaTextures(host.getDataFolder().toPath().resolve("cache"), core.data().files(), host.getLogger());
        load();
        if(playerSkins) for(Player player:Bukkit.getOnlinePlayers())assets.request(player);
        host.getServer().getPluginManager().registerEvents(this, host);
        handleSharedEvents(core.priority().stages());
        host.getServer().getPluginManager().registerEvents(new Album.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(collections, host);
        host.getServer().getPluginManager().registerEvents(new CameraMenu.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new Gallery.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new ContestMenu.Clicks(this, core.compat().inventory()), host);
        tasks.timer(1200L, 1200L, this::contestTick);
        registerPanels();
        try {
            var gui = core.gui();
            String group = Vystorm.vystorm_core._uiMethods.menu.MenuCategory.COMMUNITY.group();
            gui.registerMenu(host, "album", lang.ref("menu-album"), Material.BOOK, p -> on(Feature.ALBUM) && p.hasPermission("vystormsnapshot.use"),
                    p -> openAlbum(p, 0), group, lang.ref("menu-album-desc"));
            gui.registerMenu(host, "collections", lang.ref("collections.title"), Material.WRITABLE_BOOK, p -> on(Feature.COLLECTIONS) && p.hasPermission("vystormsnapshot.use"),
                    p -> collections.list(p, 0), group, lang.ref("collections.description"));
            gui.registerMenu(host, "gallery", lang.ref("menu-gallery"), Material.PAINTING, this::galleryOn,
                    p -> openGallery(p, 0, preference(p, "gallery-top", false), null, null), group, lang.ref("menu-gallery-desc"));
            try {
                gui.registerMenu(host, "contest", this::contestTitle, Material.GOLD_INGOT,
                        p -> activeContest() && p.hasPermission("vystormsnapshot.use"), this::openContest, group, this::contestTitle);
            } catch (NoSuchMethodError olderCore) {
                gui.registerMenu(host, "contest", lang.ref("commands.snapshot.sub.contest.description"), Material.GOLD_INGOT,
                        p -> activeContest() && p.hasPermission("vystormsnapshot.use"), this::openContest, group);
            }
        } catch (RuntimeException noMainMenu) {
            host.getLogger().fine("Vystorm Core main menu not available: " + noMainMenu);
        }
        GalleryMenuEntries.register(this, core.gui().playerMenu(), gallery, lang);
        core.settings().config().register(host, "config.yml", this::load);
        declareSwitches();
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { host.getLogger().log(Level.WARNING, "Placeholders not registered", failure); }
        rankingsReady = true;
        applyRankings();
        registerCommands();
        String admin = "vystormsnapshot.admin";
        core.admin().register(host, new AdminModule("snapshot", "Vystorm Snapshot", host.getName(), "snapshot", admin,
                "snapshot capture-form", List.of(
                    new AdminAction("capture", lang.ref("qol.capture"), admin, "capture-form", "", "", false),
                    new AdminAction("give", lang.ref("commands.snapshot.sub.give.description"), admin, "give", "PLAYER", "Steve", true),
                    // 1.25.0: the textures in two clicks; "mojang" shows the EULA and asks itself
                    new AdminAction("textures-mojang", lang.ref("textures.menu-mojang"), admin, "textures mojang", "", "", false),
                    new AdminAction("textures-own", lang.ref("textures.menu-own"), admin, "textures own", "", "", false),
                    new AdminAction("status", lang.ref("textures.menu-status"), admin, "status", "", "", false))));
        worker = core.tasks().of(host, "photo-developing").timer(1L, 1L, this::work);
        gallerySaver = core.tasks().of(host, "gallery-save").timer(200L, 200L, gallery::flush);
        try { for (int id : store.ids()) attach(Bukkit.getMap(id)); }
        catch (IOException failure) { host.getLogger().log(Level.WARNING, "Could not list stored photos", failure); }
    }

    public void onDisable() {
        if (core != null) core.admin().unregister(host);
        assetGeneration++;
        if(assets!=null)assets.close();
        if (vanilla != null) vanilla.close();
        if (worker != null) worker.cancel();
        if (gallerySaver != null) gallerySaver.cancel();
        if (gallery != null) gallery.flush();
        jobs.clear();
        // photos still queued for writing are written before the server goes on stopping
        if (store != null && !store.close(30_000)) host.getLogger().warning("Some photos could not be written to plugins/VystormSnapshot/photos in 30 s.");
        finishWrites();
        if (recipeKey != null) Bukkit.removeRecipe(recipeKey);
    }

    /** Registers the enabled tutorial during startup or after the switch changes. */
    void registerTutorial() {
        if (!host.getConfig().getBoolean(Feature.TUTORIAL.path, true)) return;
        try { core.registerTutorial(host); } catch (RuntimeException noTutorial) { host.getLogger().fine("Tutorial not registered: " + noTutorial); }
    }

    /** Every switch in /vadmin features with its one-line description in the admin's language. */
    private void declareSwitches() { declareSwitches(core.settings().config(), host, lang); }

    /** What Core receives for {@code /vadmin features} (FeatureLabelsTest runs exactly this). */
    static void declareSwitches(Vystorm.vystorm_core._uiMethods.settings.ConfigEditorInterface config, org.bukkit.plugin.Plugin plugin, Lang lang) {
        for (Feature feature : Feature.values()) {
            config.feature(plugin, feature.path, lang.ref(feature.label()), lang.ref(feature.description()));
        }
    }

    /** Registers /snapshot once; the subcommands of switched-off features stay out of help and tab completion (asked live). */
    private void registerCommands() {
        core.command().register(host, lang, commandSpec(this));
    }

    /** The namespace {@code snapshot}: album, gallery, collections, contest and the camera (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        SnapshotPlaceholders.register(registry, host, new SnapshotPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return SnapshotPlugin.this.on(feature); }
            @Override public int photos(UUID player) { return album == null ? 0 : album.of(player, null, null).size(); }
            @Override public Gallery gallery() { return gallery; }
            @Override public int galleryMax() { return galleryMax; }
            @Override public long collections(UUID player) {
                return collections == null ? 0 : collections.data.visible(player).stream().filter(c -> c.owner().equals(player)).count();
            }
            @Override public PhotoContest contest() { return contest; }
            @Override public long cooldownLeft(UUID player, long now) {
                Long last = lastShot.get(player);
                return last == null ? 0 : Math.max(0, cooldownMillis - (now - last));
            }
        }, key -> lang == null ? key : lang.ref(key));
    }

    /** True once onEnable reached the placeholders; a reload before that (the first load) declares nothing yet. */
    private boolean rankingsReady;

    /**
     * {@code snapshot:photos} and {@code snapshot:likes} for Vystorm Boards and placeholders, only on a Core with the
     * capability {@code placeholder-rankings} (0.67.0); on an older Core nothing happens and nothing else changes.
     * Runs at start and after every reload, so {@code rankings.enabled}, {@code album.enabled} and
     * {@code gallery.enabled} apply without a restart.
     */
    private void applyRankings() {
        if (!rankingsReady || core == null) return;
        boolean has;
        try { has = CoreApi.has("placeholder-rankings"); } catch (RuntimeException | LinkageError old) { has = false; }
        SnapshotPlaceholders.rankings(core.placeholders(), host, has, this::on, new SnapshotPlaceholders.RankingData() {
            @Override public java.util.Collection<Album.Entry> albumEntries() { return album == null ? List.of() : album.all(); }
            @Override public java.util.Collection<Gallery.Exhibit> exhibits() { return gallery == null || gallery.broken() != null ? List.of() : gallery.all(); }
        }, key -> lang == null ? key : lang.ref(key), host.getLogger());
    }

    private void registerPanels() {
        try {
            SnapshotPanels created = new SnapshotPanels(this, core, lang, album, gallery, contest, collections);
            created.register();
            panelMenus = created;
        } catch (RuntimeException unavailable) {
            host.getLogger().fine("Snapshot panels unavailable: " + unavailable);
        }
    }

    boolean openPanel(Player player, String name, int page, String world, String query, UUID target, String targetName, boolean top) {
        if (panelMenus == null) return false;
        try { return panelMenus.open(player, name, page, world, query, target, targetName, top); }
        catch (RuntimeException unavailable) {
            host.getLogger().fine("Snapshot panel could not open: " + unavailable);
            return false;
        }
    }

    @EventHandler public void onPanelQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        if (panelMenus != null) panelMenus.forget(event.getPlayer().getUniqueId());
    }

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
    private boolean configLoaded;

    private String load() {
        String problem = readConfig(host, configLoaded);
        if (problem != null && configLoaded) return problem;
        configLoaded = true;
        Feature.Switches before = switches;
        switches = Feature.Switches.read(host.getConfig());
        if (before != null && before.on(Feature.TUTORIAL) != switches.on(Feature.TUTORIAL)) {
            if (switches.on(Feature.TUTORIAL)) registerTutorial();
            else try { core.gui().unregisterMenu(host, "tutorial"); }
            catch (NoSuchMethodError olderCore) { host.getLogger().info("Restart to hide the tutorial on this Core version."); }
        }
        loadTextures();
        captionMax = Math.clamp(host.getConfig().getInt("captions.max-length", 80), 1, 200);
        if (lang != null) {
            lang.reload();
            flags = SnapshotFlags.register(core, host, lang);
        }
        String cameraName = host.getConfig().getString("camera.material", "SPYGLASS");
        Material material = core.compat().server().material(cameraName, null);
        if ((material == null || !material.isItem()) && !cameraName.equalsIgnoreCase("SPYGLASS"))
            host.getLogger().warning("camera.material=" + cameraName + " is unavailable; using SPYGLASS.");
        cameraMaterial = material == null || !material.isItem() ? Material.SPYGLASS : material;
        leftClick = !"right-click".equalsIgnoreCase(host.getConfig().getString("camera.trigger", "left-click"));
        String trigger = host.getConfig().getString("camera.trigger", "left-click");
        if (!List.of("left-click", "right-click").contains(trigger.toLowerCase(Locale.ROOT))) host.getLogger().warning("camera.trigger=" + trigger + " is invalid; using left-click.");
        String filmName = host.getConfig().getString("film", "PAPER");
        // film-cost.enabled off: photos are free, whatever film says
        film = !on(Feature.FILM) || "none".equalsIgnoreCase(filmName) ? null : core.compat().server().material(filmName, null);
        if (on(Feature.FILM) && !"none".equalsIgnoreCase(filmName) && (film == null || !film.isItem())) {
            if (!filmName.equalsIgnoreCase("PAPER")) host.getLogger().warning("film=" + filmName + " is unavailable; using PAPER.");
            film = Material.PAPER;
        }
        fov = Math.clamp(host.getConfig().getDouble("field-of-view", 70), 20, 120);
        distance = Math.clamp(host.getConfig().getDouble("view-distance", 96), 16, 256);
        rowsPerTick = Math.clamp(host.getConfig().getInt("rows-per-tick", 8), 1, 128);
        maxJobs = Math.clamp(host.getConfig().getInt("max-parallel-photos", 3), 1, 32);
        cooldownMillis = Math.max(0, host.getConfig().getInt("cooldown-seconds", 5)) * 1000L;
        zoomFov = Math.clamp(host.getConfig().getDouble("zoom-field-of-view", 30), 5, 120);
        flashRange = on(Feature.FLASH) ? Math.clamp(host.getConfig().getDouble("flash.range", 16), 2, 64) : 0;
        selfie = on(Feature.SELFIE);
        showLocation = on(Feature.SHOW_LOCATION);
        if (album != null) album.showLocation = showLocation;
        List<String> wanted = new ArrayList<>();
        for (String format : host.getConfig().getStringList("formats")) if (Format.parse(format) != null) wanted.add(format.toLowerCase(Locale.ROOT));
        formats = wanted.isEmpty() || !on(Feature.BIG_PHOTOS) ? List.of("1x1") : List.copyOf(wanted);
        maxMapsWithoutPermission = Math.clamp(host.getConfig().getInt("big-photos.max-maps", 16), 1, 64);
        // photo-quality.enabled off: every photo in normal quality, exactly as before 1.23.0
        qualities = on(Feature.PHOTO_QUALITY) ? Quality.list(host.getConfig().isList("photo-quality.levels")
                ? host.getConfig().getStringList("photo-quality.levels") : List.of("normal", "fine", "finer", "finest")) : List.of(Quality.NORMAL);
        Quality configured = Quality.parse(host.getConfig().getString("photo-quality.default", "fine"));
        defaultQuality = configured != null && qualities.contains(configured) ? configured : qualities.getFirst();
        maxSamples = Math.clamp(host.getConfig().getLong("photo-quality.max-samples-per-photo", 1_048_576L), 16_384L, 67_108_864L);
        tickBudgetMs = Math.clamp(host.getConfig().getDouble("render-milliseconds-per-tick", 5), 0.5, 40);
        dithering = host.getConfig().getBoolean("photo-quality.dithering", false);
        menuKey = on(Feature.MENU_KEY) && on(Feature.CAMERA_MENU);
        List<Style> wantedStyles = new ArrayList<>();
        for (String name : host.getConfig().getStringList("styles")) {
            Style style = Style.parse(name);
            if (style != null && !wantedStyles.contains(style)) wantedStyles.add(style);
        }
        styles = wantedStyles.isEmpty() || !on(Feature.STYLES) ? List.of(Style.COLOR) : List.copyOf(wantedStyles);
        List<Style.Frame> wantedFrames = new ArrayList<>();
        for (String name : host.getConfig().getStringList("frames")) {
            Style.Frame frame = Style.Frame.parse(name);
            if (frame != null && !wantedFrames.contains(frame)) wantedFrames.add(frame);
        }
        frames = wantedFrames.isEmpty() || !on(Feature.FRAMES) ? List.of(Style.Frame.NONE) : List.copyOf(wantedFrames);
        timers = on(Feature.TIMER) ? Format.timers(host.getConfig().isList("timers") ? host.getConfig().getIntegerList("timers") : List.of(0, 3, 10)) : List.of(0);
        if (timers.size() > 3 || formats.size() > 18) host.getLogger().warning("The chest camera menu shows only the first 3 timers and 18 formats.");
        galleryEnabled = on(Feature.GALLERY);
        galleryPrints = on(Feature.PRINTS);
        galleryMax = Math.max(0, host.getConfig().getInt("gallery.max-per-player", 20));
        Bukkit.removeRecipe(recipeKey);
        if (on(Feature.CRAFTABLE)) {
            ShapedRecipe recipe = new ShapedRecipe(recipeKey, camera(null));
            recipe.shape("III", "IGI", "IRI");
            recipe.setIngredient('I', Material.IRON_INGOT);
            recipe.setIngredient('G', Material.GLASS_PANE);
            recipe.setIngredient('R', Material.REDSTONE);
            Bukkit.addRecipe(recipe);
            NamespacedKey discovered = recipeKey;
            eachPlayer(this, player -> player.discoverRecipe(discovered));
        }
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null) eachPlayer(this, online -> {
            ItemStack held = online.getInventory().getItemInMainHand();
            if (isCamera(held)) describe(held, online);
        });
        if (before != null && !before.equals(switches)) {
            try { core.command().refresh(); }
            catch (RuntimeException failure) { host.getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
        applyRankings();
        return problem;
    }

    /** What {@code /snapshot status} says about the block textures. */
    enum TextureState { OFF, MISSING, LOADING, LOADED, FAILED }

    private volatile TextureState textureState = TextureState.OFF;
    private volatile String textureProblem = "";
    private volatile java.nio.file.Path texturePack;
    /** Admins who already got the missing-textures hint since they joined. */
    private final java.util.Set<UUID> textureHinted = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Snapshot's own textures (1.25.0); one instance so its cache survives a reload. */
    private final GeneratedTextures generatedTextures = new GeneratedTextures();

    /** The generated textures when rendering.generated-textures is on, else null. */
    private GeneratedTextures generatedOrNull() {
        return on(Feature.GENERATED_TEXTURES) ? generatedTextures : null;
    }

    /** True while photos use Snapshot's generated textures for blocks without a pack texture. */
    boolean generatedActive() {
        return blockTextures.generated();
    }

    private void loadTextures() {
        playerSkins = on(Feature.SKINS);
        long generation = ++assetGeneration;
        textureHinted.clear();
        if (!on(Feature.TEXTURES)) { // block-textures.enabled off: map colours
            blockTextures = BlockTextures.EMPTY;
            textureState = TextureState.OFF;
            startVanilla(null);
            if (host.getLogger() != null) host.getLogger().info("Camera texture source: none (block-textures.enabled: false), photos use flat map colours.");
            return;
        }
        GeneratedTextures own = generatedOrNull();
        var pack = host.getDataFolder().toPath().resolve(host.getConfig().getString("rendering.resource-pack", "textures.zip"));
        texturePack = pack;
        boolean fetching = startVanilla(pack);
        if (!java.nio.file.Files.isRegularFile(pack)) {
            blockTextures = BlockTextures.EMPTY.withGenerated(own);
            textureState = TextureState.MISSING;
            if (own != null) host.getLogger().info("Camera texture source: Snapshot's own generated textures (no " + pack.getFileName()
                    + (fetching ? "; the download from Mojang is running and replaces them when it is done)." : "). For Minecraft's original"
                    + " textures use the Snapshot admin menu (/vadmin) or /snapshot textures mojang."));
            else if (fetching) host.getLogger().info("Camera texture pack missing: " + pack + ". Photos use flat map colours until the download from Mojang"
                    + " (rendering.vanilla-textures) has written it.");
            else host.getLogger().warning("Camera texture pack missing: " + pack + ". Photos use flat map colours until you put a textures.zip"
                    + " (assets/minecraft/textures/block, models/block, blockstates from a Minecraft client jar) there and run /snapshot reload,"
                    + " or set rendering.generated-textures to true for Snapshot's own textures, or set rendering.vanilla-textures.download"
                    + " and rendering.vanilla-textures.accept-download to true to let the plugin download them from Mojang.");
            return;
        }
        if (textureState != TextureState.LOADED) textureState = TextureState.LOADING;
        // until the pack is read, photos keep what they had, at least the generated textures
        if (blockTextures.size() == 0) blockTextures = BlockTextures.EMPTY.withGenerated(own);
        boolean mojang = java.nio.file.Files.isRegularFile(VanillaTextures.sidecar(pack));
        boolean queued = assets.background(() -> {
            try {
                BlockTextures loaded = BlockTextures.load(pack).withGenerated(own);
                if (generation == assetGeneration) {
                    blockTextures = loaded.size() > 0 ? loaded : BlockTextures.EMPTY.withGenerated(own);
                    textureState = loaded.size() > 0 ? TextureState.LOADED : TextureState.FAILED;
                    textureProblem = loaded.size() > 0 ? "" : "no block textures inside (assets/minecraft/textures/block)";
                    if (loaded.size() > 0) host.getLogger().info("Camera textures loaded: " + loaded.size() + ". Camera texture source: " + pack.getFileName()
                            + (mojang ? " (downloaded from Mojang)" : " (your own file)") + (own != null ? ", Snapshot's generated textures for blocks it lacks." : "."));
                    else host.getLogger().warning("Camera texture pack " + pack + " has no block textures in assets/minecraft/textures/block; photos use "
                            + (own != null ? "Snapshot's generated textures." : "map colours."));
                }
            } catch (IOException | RuntimeException failure) {
                if (generation == assetGeneration) {
                    textureState = TextureState.FAILED;
                    textureProblem = String.valueOf(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
                }
                host.getLogger().log(Level.WARNING, "Could not load camera textures; previous textures remain active", failure);
            }
        });
        if (!queued) { textureState = TextureState.FAILED; textureProblem = "the loader is busy, run /snapshot reload again"; }
    }

    /**
     * Starts the opt-in download from Mojang when both keys are true (it checks itself whether textures.zip is the
     * plugin's own and up to date). A finished download loads the textures again on the server thread. {@code pack}
     * null: block textures are off, so nothing is downloaded.
     */
    private boolean startVanilla(java.nio.file.Path pack) {
        if (vanilla == null) return false;
        var config = host.getConfig();
        var settings = new VanillaTextures.Settings(pack != null && on(Feature.VANILLA_TEXTURES),
                config.getBoolean("rendering.vanilla-textures.accept-download", false),
                config.getString("rendering.vanilla-textures.version", VanillaTextures.AUTO),
                VanillaTextures.serverMinecraftVersion(), pack);
        return vanilla.start(settings, () -> {
            try {
                later(this, () -> {
                    if (!host.isEnabled()) return;
                    // the admin chose "own" while the download was still running: keep its result aside
                    if (!on(Feature.VANILLA_TEXTURES)) putAside(pack);
                    loadTextures();
                });
            } catch (RuntimeException stopped) { /* plugin disabled meanwhile: the next start loads the zip */ }
        });
    }

    /** The line about the download from Mojang in {@code /snapshot status}. */
    private void vanillaStatus(CommandSender sender, String path) {
        if (vanilla == null) return;
        VanillaTextures.Status state = vanilla.status();
        String version = String.valueOf(state.version());
        switch (state.state()) {
            case OFF -> lang.send(sender, "status.vanilla-off");
            case CONSENT -> lang.send(sender, "status.vanilla-consent");
            case OWN_FILE -> lang.send(sender, "status.vanilla-own-file", "path", path);
            case CHECKING -> lang.send(sender, "status.vanilla-checking");
            case DOWNLOADING -> lang.send(sender, "status.vanilla-downloading", "version", version, "percent", Integer.toString(state.percent()),
                    "size", VanillaTextures.mb(state.size()));
            case DONE -> lang.send(sender, "status.vanilla-done", "version", version,
                    "date", state.date() == null ? "?" : state.date().substring(0, Math.min(10, state.date().length())));
            case FAILED -> {
                if (state.retryAt() > 0) lang.send(sender, "status.vanilla-retrying", "problem", String.valueOf(state.problem()),
                        "time", SkinCache.duration(Math.max(0, state.retryAt() - System.currentTimeMillis())));
                else lang.send(sender, "status.vanilla-failed", "problem", String.valueOf(state.problem()));
            }
        }
    }

    /** {@code /snapshot status}: block textures and player skins as the photos see them now. */
    void status(CommandSender sender) {
        lang.send(sender, "status.title");
        String path = String.valueOf(texturePack == null ? host.getDataFolder().toPath().resolve("textures.zip") : texturePack);
        switch (textureState) {
            case OFF -> lang.send(sender, "status.textures-off");
            case MISSING -> lang.send(sender, blockTextures.generated() ? "status.textures-generated" : "status.textures-missing", "path", path);
            case LOADING -> lang.send(sender, "status.textures-loading", "path", path);
            case LOADED -> {
                lang.send(sender, "status.textures-loaded", "count", Integer.toString(blockTextures.size()), "path", path);
                if (blockTextures.generated()) lang.send(sender, "status.textures-generated-rest");
            }
            case FAILED -> lang.send(sender, "status.textures-failed", "path", path, "problem", textureProblem,
                    "count", Integer.toString(blockTextures.size()));
        }
        vanillaStatus(sender, path);
        renderStatus(sender);
        if (!playerSkins || assets == null) { lang.send(sender, "status.skins-off"); return; }
        SkinCache.Status skins = assets.status();
        if (skins.lastFailure() == null) lang.send(sender, "status.skins-on", "count", Integer.toString(skins.cached()));
        else lang.send(sender, "status.skins-failure", "count", Integer.toString(skins.cached()), "waiting", Integer.toString(skins.waiting()),
                "problem", skins.lastFailure(), "ago", SkinCache.duration(System.currentTimeMillis() - skins.lastFailureAt()));
    }

    /** Photo quality settings and the server time the last photos cost (1.23.0). */
    private void renderStatus(CommandSender sender) {
        // fields may be unset in a plugin built by hand (tests) before load()
        Quality shown = defaultQuality == null ? Quality.NORMAL : defaultQuality;
        List<Quality> levels = qualities == null ? List.of(shown) : qualities;
        lang.send(sender, "status.quality", "quality", lang.plain(sender, "quality-" + shown.id),
                "levels", String.join(", ", levels.stream().map(q -> q.id).toList()), "budget", String.format(Locale.ROOT, "%.1f", tickBudgetMs),
                "jobs", Integer.toString(jobs == null ? 0 : jobs.size()));
        if (recentRenders != null) for (String[] r : recentRenders) lang.send(sender, "status.render", "format", r[0], "quality", r[1], "rays", r[2], "ms", r[3],
                "ticks", r[4], "seconds", r[5], "per-tick", r[6], "save", r[7]);
    }

    /** Once per session: an admin who takes a photo while the textures are missing is told where the file goes. */
    private void textureHint(Player player) {
        if (textureState != TextureState.MISSING || blockTextures.generated() || !player.hasPermission("vystormsnapshot.admin") || !textureHinted.add(player.getUniqueId())) return;
        lang.send(player, "status.textures-hint", "path", String.valueOf(texturePack));
    }

    /**
     * {@code /snapshot textures [mojang|own] [confirm]} and the two entries in the admin menu (1.25.0). "mojang" shows
     * the Minecraft EULA sentence and link, asks for confirmation (a dialog for players, "confirm" from the console),
     * then turns on rendering.vanilla-textures.download and accept-download and starts the existing download. "own"
     * turns the download off and puts the plugin's downloaded textures.zip aside in cache/ (never deleted), so Snapshot's
     * generated textures show again; switching back to Mojang reuses that file without a new download.
     */
    void textures(CommandSender sender, String source, String confirmation) {
        if (source == null) { status(sender); lang.send(sender, "textures.usage"); return; }
        switch (source.toLowerCase(Locale.ROOT)) {
            case "mojang" -> {
                if (sender instanceof Player player) {
                    core.dialogs().confirm(host, player, lang.ref("textures.menu-mojang"), lang.plain(player, "textures.eula"),
                            () -> useMojang(player), () -> {}, who -> who.hasPermission("vystormsnapshot.admin"));
                } else if ("confirm".equalsIgnoreCase(confirmation)) {
                    useMojang(sender);
                } else {
                    lang.send(sender, "textures.eula");
                    lang.send(sender, "textures.console-confirm");
                }
            }
            case "own" -> useOwn(sender);
            default -> lang.send(sender, "textures.usage");
        }
    }

    /** Moves the plugin's own downloaded zip and its sidecar into cache/ (kept for a later switch back); true when done or nothing to move. */
    private boolean putAside(java.nio.file.Path pack) {
        var side = VanillaTextures.sidecar(pack);
        if (!java.nio.file.Files.isRegularFile(pack) || !java.nio.file.Files.isRegularFile(side)) return true;
        var aside = parked(pack);
        try {
            java.nio.file.Files.createDirectories(aside[0].getParent());
            java.nio.file.Files.move(pack, aside[0], java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.nio.file.Files.move(side, aside[1], java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException failure) {
            host.getLogger().log(Level.WARNING, "Could not put the downloaded Mojang textures aside", failure);
            return false;
        }
    }

    /** Where "own" puts the plugin's downloaded zip and its sidecar aside. */
    private java.nio.file.Path[] parked(java.nio.file.Path pack) {
        var cache = host.getDataFolder().toPath().resolve("cache");
        return new java.nio.file.Path[]{cache.resolve("mojang-" + pack.getFileName()), cache.resolve("mojang-" + VanillaTextures.sidecar(pack).getFileName())};
    }

    private java.nio.file.Path pack() {
        return host.getDataFolder().toPath().resolve(host.getConfig().getString("rendering.resource-pack", "textures.zip"));
    }

    /** Re-reads config.yml first: a file with a YAML error is never saved over. */
    private boolean setTextureKeys(CommandSender sender, boolean mojang) {
        String problem = readConfig(host, true);
        if (problem != null) { lang.send(sender, "config-error", "problem", problem); return false; }
        var config = host.getConfig();
        config.set("rendering.vanilla-textures.download", mojang);
        config.set("rendering.vanilla-textures.accept-download", mojang);
        config.set(Feature.TEXTURES.path, true);
        if (!mojang) config.set(Feature.GENERATED_TEXTURES.path, true);
        host.saveConfig();
        return true;
    }

    private void useMojang(CommandSender sender) {
        if (!sender.hasPermission("vystormsnapshot.admin")) return;
        var pack = pack();
        var aside = parked(pack);
        try {
            // a download put aside by "own" comes back without downloading again
            if (!java.nio.file.Files.exists(pack) && java.nio.file.Files.isRegularFile(aside[0]) && java.nio.file.Files.isRegularFile(aside[1])) {
                java.nio.file.Files.move(aside[0], pack);
                java.nio.file.Files.move(aside[1], VanillaTextures.sidecar(pack), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            host.getLogger().log(Level.WARNING, "Could not move the earlier Mojang textures back; they are downloaded again", failure);
        }
        if (!setTextureKeys(sender, true)) return;
        String problem = load();
        if (problem != null) { lang.send(sender, "config-error", "problem", problem); return; }
        boolean foreign = java.nio.file.Files.isRegularFile(pack) && !java.nio.file.Files.isRegularFile(VanillaTextures.sidecar(pack));
        lang.send(sender, foreign ? "textures.own-file-kept" : "textures.mojang-started", "path", String.valueOf(pack));
        vanillaStatus(sender, String.valueOf(pack));
    }

    private void useOwn(CommandSender sender) {
        var pack = pack();
        var side = VanillaTextures.sidecar(pack);
        boolean foreign = java.nio.file.Files.isRegularFile(pack) && !java.nio.file.Files.isRegularFile(side);
        if (!setTextureKeys(sender, false)) return;
        if (!foreign && !putAside(pack)) lang.send(sender, "storage-error");
        String problem = load();
        if (problem != null) { lang.send(sender, "config-error", "problem", problem); return; }
        lang.send(sender, foreign ? "textures.own-file-in-use" : "textures.own-active", "path", String.valueOf(pack));
    }

    static boolean captionDefaults(org.bukkit.configuration.file.FileConfiguration config) {
        if (config.contains("captions.max-length", true)) return false;
        config.set("captions.max-length", 80);
        return true;
    }

    /** The answer of a command or menu action: the chat line's key and values; ok when something was saved or sent. */
    record Msg(boolean ok, String key, Object... args) {}

    void send(CommandSender sender, Msg msg) { lang.send(sender, msg.key(), msg.args()); }

    /** Captions belong to the album record, so future prints and gallery icons share the same text. */
    void caption(Player player, String text) {
        if (off(player, Feature.CAPTIONS)) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!(held.getItemMeta() instanceof MapMeta meta) || !meta.hasMapView() || meta.getMapView() == null) {
            lang.send(player, "caption-missing");
            return;
        }
        int map = meta.getMapView().getId();
        Msg result = caption(player, map, text);
        if (result.ok()) {
            core.compat().platform().lore(meta, core.compat().platform().lore(Album.icon(core.compat().platform(), meta.getMapView(), album.entry(map), lang, player)));
            held.setItemMeta(meta);
        }
        send(player, result);
    }

    /** captions.enabled: the caption field of the album menu (1.22.0). */
    boolean captionsOn() { return on(Feature.CAPTIONS); }

    /** {@code /snapshot caption} for a photo of the album menu (1.22.0): same checks and texts, no held print needed. */
    Msg caption(Player player, int map, String text) {
        if (!on(Feature.CAPTIONS)) return new Msg(false, "feature-off");
        Album.Caption result = album.caption(map, player.getUniqueId(), text, captionMax);
        if (result != Album.Caption.SAVED)
            return new Msg(false, "caption-" + result.name().toLowerCase(Locale.ROOT).replace('_', '-'), "max", Integer.toString(captionMax));
        return new Msg(true, album.entry(map).caption().isEmpty() ? "caption-cleared" : "caption-saved");
    }

    int captionMax() { return captionMax; }

    ItemStack camera(Player forLanguage) {
        ItemStack item = new ItemStack(cameraMaterial);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(cameraKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        describe(item, forLanguage);
        return item;
    }

    /** Camera lore: how to shoot, the current film style, format and frame, and how to open the camera menu. */
    private void describe(ItemStack camera, Player viewer) {
        List<Component> lore = new ArrayList<>();
        String format = effectiveFormat(viewer, camera);
        int[] dimensions = Format.parse(format);
        lore.add(lang.component(viewer, leftClick ? "camera-lore-left" : "camera-lore-right")
                .append(Component.text(" · ")).append(price(viewer, dimensions[0] * dimensions[1])));
        lore.add(lang.component(viewer, "camera-lore-settings", "style", lang.plain(viewer, "style-" + styleOf(camera).id),
                "format", format, "frame", lang.plain(viewer, "frame-" + frameOf(camera).id)));
        if (qualities.size() > 1) lore.add(lang.component(viewer, "camera-lore-quality", "quality", lang.plain(viewer, "quality-" + effectiveQuality(format, qualityOf(camera)).id)));
        int timer = timerOf(camera);
        if (selfie && on(Feature.CAMERA_MENU)) lore.add(Component.text("/snapshot camera selfie-mode"));
        if (timer > 0) lore.add(lang.component(viewer, "camera-lore-timer", "seconds", Integer.toString(timer)));
        if (on(Feature.CAMERA_MENU)) lore.add(lang.component(viewer, "camera-lore-sneak-menu"));
        if (menuKey && preference(viewer, "swap-menu", true)) lore.add(lang.component(viewer, "camera-lore-menu"));
        core.compat().platform().editMeta(camera, meta -> {
            core.compat().platform().displayName(meta, lang.component(viewer, "camera-name").decoration(TextDecoration.ITALIC, false));
            core.compat().platform().lore(meta, lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        });
    }

    public void onEquip(org.bukkit.event.player.PlayerItemHeldEvent event) {
        ItemStack camera = event.getPlayer().getInventory().getItem(event.getNewSlot());
        if (isCamera(camera)) describe(camera, event.getPlayer());
    }

    public void onCraft(org.bukkit.event.inventory.PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (isCamera(result) && !event.getViewers().isEmpty() && event.getViewers().getFirst() instanceof Player player) {
            describe(result, player);
            event.getInventory().setResult(result);
        }
    }

    boolean preference(Player player, String key, boolean fallback) {
        if (player == null || player.getPersistentDataContainer() == null) return fallback;
        Byte setting = player.getPersistentDataContainer().get(new NamespacedKey(host, key), PersistentDataType.BYTE);
        return setting == null ? fallback : setting != 0;
    }

    void preference(Player player, String key, boolean value, boolean notify) {
        player.getPersistentDataContainer().set(new NamespacedKey(host, key), PersistentDataType.BYTE, (byte) (value ? 1 : 0));
        if (notify) player.sendMessage(key + " " + (value ? "✓" : "✗"));
    }

    private void cameraOption(Player player, String key) {
        if (key == null) { openCameraMenu(player); return; }
        if (key.equals("pickup")) { collectPrints(player); return; }
        if (key.equals("location")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!(held.getItemMeta() instanceof org.bukkit.inventory.meta.MapMeta meta) || meta.getMapView() == null) { lang.send(player, "postcard.no-photo"); return; }
            int map = meta.getMapView().getId();
            Album.Entry photo = album.entry(map);
            if (photo == null || !photo.photographer().equals(player.getUniqueId()) || photo.where().isEmpty()) { lang.send(player, "denied"); return; }
            core.dialogs().confirm(host, player, lang.ref("panel.location"), photo.where() + " · " + (photo.sharedLocation() ? "✗" : "✓"),
                    () -> { if (!album.shareLocation(player.getUniqueId(), map, !photo.sharedLocation())) lang.send(player, "storage-error"); },
                    () -> {}, who -> showLocation);
            return;
        }
        if (!List.of("swap-menu", "sneak-selfie", "selfie-mode", "like-alerts", "contest-news").contains(key)) { lang.send(player, "hold-camera"); return; }
        boolean fallback = !key.equals("selfie-mode") && !key.equals("contest-news");
        preference(player, key, !preference(player, key, fallback), true);
        ItemStack held = player.getInventory().getItemInMainHand();
        if (isCamera(held)) describe(held, player);
    }

    List<Style> styles() { return styles; }

    String effectiveFormat(Player player, ItemStack camera) {
        String requested = formatOf(camera);
        return formats.contains(requested) && mayUse(player, requested) ? requested : "1x1";
    }

    Quality effectiveQuality(String format, Quality requested) {
        int[] size = Format.parse(format);
        int maps = size == null ? 1 : size[0] * size[1];
        return Quality.fitting(requested, (long) maps * Optics.SIZE * Optics.SIZE, maxSamples);
    }

    Component price(Player player, int units) {
        if (film == null || (player != null && player.getGameMode() == GameMode.CREATIVE)) return Component.text("0");
        return Component.text(units + " × ").append(Component.translatable(film.getTranslationKey()));
    }

    private void shortage(Player player, int units) {
        Component line = lang.component(player, "no-film", "film", "◊")
                .replaceText(change -> change.matchLiteral("◊").replacement(price(player, units)));
        core.compat().platform().sendActionBar(player, line);
    }

    List<String> formats() { return formats; }

    /** The formats {@code player} may choose: big ones (more than big-photos.max-maps maps) need vystormsnapshot.format.large. */
    List<String> formats(Player player) {
        return formats.stream().filter(format -> mayUse(player, format)).toList();
    }

    boolean mayUse(Player player, String format) {
        int[] size = Format.parse(format);
        return size != null && (size[0] * size[1] <= maxMapsWithoutPermission || player == null || player.hasPermission("vystormsnapshot.format.large"));
    }

    List<Style.Frame> frames() { return frames; }

    List<Integer> timers() { return timers; }

    /** Self-timer seconds of a camera; 0 (no timer) when unset or switched off by the admin. */
    int timerOf(ItemStack camera) {
        Integer seconds = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(timerKey, PersistentDataType.INTEGER);
        return seconds != null && timers.contains(seconds) ? seconds : 0;
    }

    /** The film style of a camera; cameras without one (or with a style the admin switched off) use the first allowed. */
    Style styleOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(styleKey, PersistentDataType.STRING);
        Style style = Style.parse(id == null ? "color" : id);
        return style != null && styles.contains(style) ? style : styles.contains(Style.COLOR) ? Style.COLOR : styles.getFirst();
    }

    Style.Frame frameOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(frameKey, PersistentDataType.STRING);
        Style.Frame frame = Style.Frame.parse(id == null ? "none" : id);
        return frame != null && frames.contains(frame) ? frame : frames.contains(Style.Frame.NONE) ? Style.Frame.NONE : frames.getFirst();
    }

    List<Quality> qualities() { return qualities; }

    /** Photo quality of a camera; cameras without one (or with a level the admin removed) use photo-quality.default. */
    Quality qualityOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(qualityKey, PersistentDataType.STRING);
        Quality quality = Quality.parse(id);
        return quality != null && qualities.contains(quality) ? quality : defaultQuality;
    }

    void openCameraMenu(Player player) {
        if (off(player, Feature.CAMERA_MENU)) return;
        if (openPanel(player, "camera", 0, null, null, null, null, false)) return;
        openCameraChest(player);
    }

    void openCameraChest(Player player) {
        ItemStack camera = player.getInventory().getItemInMainHand();
        if (!isCamera(camera)) { lang.send(player, "hold-camera"); return; }
        player.openInventory(CameraMenu.open(core.compat().platform(), this, lang, player, camera));
    }

    /** A click in the camera menu: change a setting of the camera in hand, or open the album or the gallery. */
    void cameraSetting(Player player, String setting) { cameraSetting(player, setting, true); }

    void cameraSetting(Player player, String setting, boolean reopen) {
        cameraSetting(player, player.getInventory().getItemInMainHand(), setting, reopen);
    }

    /**
     * {@code camera} is the item to change: the main hand for the chest menu, the slot a Core screen was opened with
     * for the screen (a Core screen hides the hand by selecting an empty slot while it is open).
     */
    void cameraSetting(Player player, ItemStack camera, String setting, boolean reopen) {
        if (setting.equals("album")) { openAlbum(player, 0); return; }
        if (setting.equals("gallery")) { if (galleryOn(player)) openGallery(player, 0, preference(player, "gallery-top", false), null, null); return; }
        if (!isCamera(camera)) { player.closeInventory(); lang.send(player, "hold-camera"); return; }
        String[] parts = setting.split(":", 2);
        if (parts[0].equals("timer")) {
            int seconds;
            try { seconds = Integer.parseInt(parts[1]); } catch (NumberFormatException wrong) { return; }
            if (!timers.contains(seconds)) return;
            core.compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(timerKey, PersistentDataType.INTEGER, seconds));
            describe(camera, player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
            if (reopen) openCameraMenu(player);
            return;
        }
        NamespacedKey key = switch (parts[0]) {
            case "style" -> Style.parse(parts[1]) != null && styles.contains(Style.parse(parts[1])) ? styleKey : null;
            case "frame" -> Style.Frame.parse(parts[1]) != null && frames.contains(Style.Frame.parse(parts[1])) ? frameKey : null;
            case "format" -> formats.contains(parts[1]) && mayUse(player, parts[1]) ? formatKey : null;
            case "quality" -> Quality.parse(parts[1]) != null && qualities.contains(Quality.parse(parts[1])) ? qualityKey : null;
            default -> null;
        };
        if (key == null) return;
        core.compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, parts[1]));
        describe(camera, player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
        if (reopen) openCameraMenu(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        // swap-hand key (F) with the camera in the main hand opens the camera menu instead of moving it
        if (!menuKey || !preference(event.getPlayer(), "swap-menu", true) || !isCamera(event.getPlayer().getInventory().getItemInMainHand())) return;
        if (!event.getPlayer().hasPermission("vystormsnapshot.use")) return;
        event.setCancelled(true);
        openCameraMenu(event.getPlayer());
    }

    boolean isCamera(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(cameraKey, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (on(Feature.CRAFTABLE)) event.getPlayer().discoverRecipe(recipeKey);
        if(playerSkins)assets.request(event.getPlayer());
        Player joined = event.getPlayer();
        if (preference(joined, "timer-pending", false)) {
            preference(joined, "timer-pending", false, false);
            lang.send(joined, "timer-cancelled");
        }
        collectPrints(joined);
        int prize = contest.claimXp(joined.getUniqueId());
        if (prize > 0) joined.giveExp(prize);
        if (postcards != null && postcardsEnabled() && !postcards.inboxOnly(joined.getUniqueId()) && postcards.pending(joined.getUniqueId()) > 0)
            tasks.entityLater(joined, 60L, () -> { if (joined.isOnline()) collectPostcards(joined, false); });
    }

    // ---- postcards ----

    private boolean postcardsEnabled() { return on(Feature.POSTCARDS) && host.getConfig().getBoolean(Feature.POSTCARDS.path, true); }

    /** {@code /snapshot postcard PLAYER [greeting]}: sends a copy of the held photo. */
    void postcard(Player sender, String to, String greeting) {
        if (!postcardsEnabled()) { lang.send(sender, "feature-off"); return; }
        ItemStack held = sender.getInventory().getItemInMainHand();
        if (!(held.getItemMeta() instanceof MapMeta meta) || !meta.hasMapView() || meta.getMapView() == null || album.entry(meta.getMapView().getId()) == null) {
            lang.send(sender, "postcard.no-photo"); return;
        }
        send(sender, postcard(sender, meta.getMapView().getId(), byName(to), to, greeting));
    }

    /** A player by the name typed (command, the menu's name prompt); null when the server does not know it. */
    org.bukkit.OfflinePlayer byName(String name) {
        // Core's platform part: Bukkit.getOfflinePlayerIfCached is Paper API, Spigot has no such method
        return name == null || name.isBlank() ? null : core.compat().platform().getOfflinePlayerIfCached(name.strip());
    }

    /** A player the menu's player picker chose. */
    org.bukkit.OfflinePlayer byId(UUID id) { return id == null ? null : Bukkit.getOfflinePlayer(id); }

    /** The postcard button of the album menu: postcards on and the command's permission (1.22.0). */
    boolean postcardsOn(Player player) { return postcardsEnabled() && player.hasPermission("vystormsnapshot.postcard"); }

    /**
     * Sends a copy of photo {@code map} as a postcard: the code of {@code /snapshot postcard}, shared by the command
     * (the held photo) and the album menu (1.22.0). {@code to} is the name for the "unknown player" line.
     */
    Msg postcard(Player sender, int map, org.bukkit.OfflinePlayer target, String to, String greeting) {
        if (!postcardsEnabled()) return new Msg(false, "feature-off");
        if (album.entry(map) == null) return new Msg(false, "postcard.no-photo");
        if (target == null || (!target.hasPlayedBefore() && !target.isOnline())) return new Msg(false, "postcard.unknown", "player", to == null ? "?" : to);
        if (target.getUniqueId().equals(sender.getUniqueId())) return new Msg(false, "postcard.self");
        if (postcards.blocked(target.getUniqueId(), sender.getUniqueId())) return new Msg(false, "postcard-blocked");
        String text = Postcards.clean(greeting);
        if (text == null) return new Msg(false, "postcard.too-long", "max", Postcards.MAX_TEXT);
        long now = System.currentTimeMillis();
        int perDay = Math.clamp(host.getConfig().getInt("postcards.per-day", 10), 1, 1000);
        if (!sender.hasPermission("vystormsnapshot.admin") && !postcards.mayBeSent(sender.getUniqueId(), now, perDay)) return new Msg(false, "postcard-limit-time", "max", perDay, "minutes", postcards.minutesUntilAllowed(sender.getUniqueId(), now, perDay));
        Postcards.Card card = new Postcards.Card(album.set(map).getFirst(), sender.getUniqueId(), sender.getName(), text, now);
        Player online = target.getPlayer();
        if (postcards.pending(target.getUniqueId()) >= Postcards.MAX_PENDING) return new Msg(false, "postcard.mailbox-full", "player", target.getName());
        if (!postcards.keep(target.getUniqueId(), card, true)) return new Msg(false, "storage-error");
        if (online == null || postcards.inboxOnly(target.getUniqueId()) || !deliver(online, card, true, true)) {
            if (online != null) lang.send(online, "postcard.waiting", "count", postcards.pending(online.getUniqueId()));
            else try { core.message().inbox().send(host, target.getUniqueId(), "postcard.inbox", "player", sender.getName()); }
            catch (RuntimeException noInbox) { host.getLogger().fine("Inbox unavailable: " + noInbox); }
        }
        return new Msg(true, "postcard.sent", "player", target.getName() == null ? to : target.getName());
    }

    /** Core's player picker (Core 0.71.0); older Cores ask for the name in a text prompt. */
    boolean playerPicker() { return CoreApi.has("player-picker"); }

    /**
     * "Send as postcard" from the album chest (Q on a photo): player through the picker (or a typed name), then the
     * optional greeting, then {@code back} opens the chest again.
     */
    void postcardFromChest(Player player, int map, Runnable back) {
        Album.Entry photo = album.entry(map);
        if (!postcardsOn(player) || photo == null || !photo.photographer().equals(player.getUniqueId())) { lang.send(player, "denied"); return; }
        player.closeInventory();
        if (playerPicker()) {
            try { SnapshotPicks.postcardFromChest(core, this, lang, player, map, back); return; }
            catch (LinkageError olderCore) { host.getLogger().fine("Player picker not available: " + olderCore); }
        }
        postcardByName(player, map, null, back);
    }

    /** No picker: the name in a Core text prompt; {@code greeting} null = ask for it afterwards too. */
    void postcardByName(Player player, int map, String greeting, Runnable back) {
        prompt(player, "panel.postcard-player-prompt", "", "/snapshot postcard PLAYER [TEXT]", name -> {
            if (name.isBlank()) { back.run(); return; }
            if (greeting == null) greetingThenSend(player, map, byName(name), name.strip(), back);
            else { send(player, postcard(player, map, byName(name), name.strip(), greeting)); back.run(); }
        }, back);
    }

    /** The optional greeting, then the card goes out and {@code back} runs. */
    void greetingThenSend(Player player, int map, org.bukkit.OfflinePlayer target, String name, Runnable back) {
        prompt(player, "panel.postcard-text-prompt", "", "/snapshot postcard PLAYER [TEXT]", text -> {
            send(player, postcard(player, map, target, name, text));
            back.run();
        }, back);
    }

    /** "Edit caption" from the album chest (Ctrl+Q on a photo): the caption in a text prompt, then the chest again. */
    void captionFromChest(Player player, int map, Runnable back) {
        Album.Entry photo = album.entry(map);
        if (!captionsOn() || photo == null || !photo.photographer().equals(player.getUniqueId())) { lang.send(player, "denied"); return; }
        player.closeInventory();
        prompt(player, "panel.caption-prompt", photo.caption(), "/snapshot caption TEXT", text -> {
            send(player, caption(player, map, text));
            back.run();
        }, back);
    }

    /** A Core text prompt; on Cores that cannot show one the command is named instead. */
    private void prompt(Player player, String questionKey, String initial, String command, java.util.function.Consumer<String> submit, Runnable cancel) {
        try {
            core.dialogs().prompt(host, player, lang.ref("menu-album"), lang.ref(questionKey), initial == null ? "" : initial,
                    text -> { if (player.isOnline() && host.isEnabled()) submit.accept(text == null ? "" : text); },
                    () -> { if (player.isOnline() && host.isEnabled()) cancel.run(); }, Player::isOnline);
        } catch (RuntimeException | LinkageError noDialog) {
            host.getLogger().fine("Text prompt not available: " + noDialog);
            lang.send(player, "panel.prompt-failed", "command", command);
        }
    }

    /** {@code /snapshot postcards}: takes waiting postcards into free inventory slots. */
    void collectPostcards(Player player, boolean manual) {
        if (!postcardsEnabled()) { if (manual) lang.send(player, "feature-off"); return; }
        int waiting = postcards.pending(player.getUniqueId());
        if (waiting == 0) { if (manual) lang.send(player, "postcard.none"); return; }
        for (Postcards.Card card : postcards.waiting(player.getUniqueId())) {
            if (player.getInventory().firstEmpty() < 0) break;
            deliver(player, card, true);
        }
        int left = waitingPostcards(player);
        if (waiting > left) {
            player.playSound(player.getLocation(), "minecraft:item.book.page_turn", 0.8f, 1.1f);
            lang.send(player, "postcard-collected", "count", waiting - left);
        }
        if (manual || left > 0) lang.send(player, "qol.remaining", "count", left);
    }

    private void postcardMode(Player player, String option, String name) {
        if (!postcardsOn(player)) { lang.send(player, "feature-off"); return; }
        boolean saved;
        switch (option.toLowerCase(Locale.ROOT)) {
            case "auto", "inbox" -> saved = postcards.deliveryMode(player.getUniqueId(), option.equalsIgnoreCase("inbox"));
            case "block", "unblock" -> {
                var target = name == null ? null : core.compat().platform().getOfflinePlayerIfCached(name);
                if (target == null) { lang.send(player, "unknown-player"); return; }
                saved = postcards.block(player.getUniqueId(), target.getUniqueId(), option.equalsIgnoreCase("block"));
            }
            default -> { player.sendMessage("/snapshot postcards auto|inbox|block PLAYER|unblock PLAYER"); return; }
        }
        if (saved) player.sendMessage("✓ " + option + (name == null ? "" : " " + name));
        else lang.send(player, "storage-error");
    }

    int waitingPostcards(Player player) { return postcards.pending(player.getUniqueId()); }

    private boolean deliver(Player player, Postcards.Card card, boolean queued) {
        return deliver(player, card, queued, !queued);
    }

    private boolean deliver(Player player, Postcards.Card card, boolean queued, boolean announce) {
        int slot = player.getInventory().firstEmpty();
        if (slot < 0) return false;
        MapView view = Bukkit.getMap(card.map());
        if (view == null) return false;
        ItemStack item = Album.icon(core.compat().platform(), view, album.entry(card.map()), lang, player);
        List<net.kyori.adventure.text.Component> lore = new ArrayList<>(java.util.Optional.ofNullable(core.compat().platform().lore(item)).orElse(List.of()));
        lore.addFirst(lang.component(player, "postcard.lore", "player", card.fromName()).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        if (!card.text().isEmpty()) lore.add(1, net.kyori.adventure.text.Component.text("„" + card.text() + "“").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, true));
        if (album.set(card.map()).size() > 1) lore.add(lang.component(player, "postcard-preview"));
        core.compat().platform().lore(item, lore);
        core.compat().platform().editMeta(item, meta -> meta.getPersistentDataContainer().set(new NamespacedKey(host, "postcard"), PersistentDataType.BYTE, (byte) 1));
        player.getInventory().setItem(slot, item);
        if (queued && !postcards.acknowledge(player.getUniqueId(), card)) {
            player.getInventory().setItem(slot, null);
            return false;
        }
        if (!announce) return true;
        lang.send(player, card.text().isEmpty() ? "postcard.received" : "postcard.received-text", "player", card.fromName(), "text", card.text());
        player.playSound(player.getLocation(), "minecraft:item.book.page_turn", 0.8f, 1.1f);
        return true;
    }

    @EventHandler
    public void onSkinQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        synchronized (queue) { queue.remove(event.getPlayer().getUniqueId()); }
        formatWarnings.remove(event.getPlayer().getUniqueId());
        timerRunning.remove(event.getPlayer().getUniqueId());
        assets.forget(event.getPlayer().getUniqueId());
        textureHinted.remove(event.getPlayer().getUniqueId());
    }

    /**
     * Using the camera goes through Core's stages, so Core decides when it runs among all Vystorm plugins: it is the
     * plugin's own feature (ACT), after every protection. It also takes clicks that arrive cancelled, because a click
     * into the air always does.
     */
    void handleSharedEvents(EventStages stages) {
        stages.handle(host, PlayerInteractEvent.class, EventStage.ACT, true, this::onUse);
        stages.handle(host, org.bukkit.event.player.PlayerItemHeldEvent.class, EventStage.ACT, this::onEquip);
        stages.handle(host, org.bukkit.event.inventory.PrepareItemCraftEvent.class, EventStage.ACT, this::onCraft);
    }

    /** Stage ACT, registered in {@link #handleSharedEvents} for cancelled clicks too. */
    public void onUse(PlayerInteractEvent event) {
        if (!on(Feature.CAMERA)) return; // camera.enabled off: the camera is an ordinary item
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack held = event.getItem();
        if (held != null && held.getType() == Material.FILLED_MAP && event.getPlayer().isSneaking()
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && held.getItemMeta() instanceof org.bukkit.inventory.meta.MapMeta meta && meta.getMapView() != null
                && meta.getPersistentDataContainer().has(new NamespacedKey(host, "postcard"), PersistentDataType.BYTE)) {
            event.setCancelled(true);
            preview(event.getPlayer(), meta.getMapView().getId(), who -> who.isOnline() && postcardsEnabled(), () -> {});
            return;
        }
        if (!isCamera(held)) return;
        Action action = event.getAction();
        boolean left = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (right && event.getPlayer().isSneaking() && on(Feature.CAMERA_MENU)) {
            event.setCancelled(true);
            if (!event.getPlayer().hasPermission("vystormsnapshot.use")) { lang.send(event.getPlayer(), "denied"); return; }
            openCameraMenu(event.getPlayer());
            return;
        }
        if (leftClick ? !left : !right) return;
        if (!flags.mayTakePhoto(event.getPlayer())) return;
        event.setCancelled(true);
        shoot(event.getPlayer());
    }

    private void shoot(Player player) {
        shoot(player, false);
    }

    private void shoot(Player player, boolean acceptsTemporary) {
        if (!player.hasPermission("vystormsnapshot.use")) { lang.send(player, "denied"); return; }
        boolean queued; // the queue is shared by the players' threads (Folia)
        synchronized (queue) { queued = queue.remove(player.getUniqueId()) != null; }
        if (queued || timerRunning.remove(player.getUniqueId()) != null) {
            preference(player, "timer-pending", false, false);
            lang.send(player, "timer-cancelled");
            lastShot.remove(player.getUniqueId());
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastShot.get(player.getUniqueId());
        if (last != null && now - last < cooldownMillis) {
            core.compat().platform().sendActionBar(player, lang.component(player, "cooldown", "seconds", Long.toString((cooldownMillis - (now - last) + 999) / 1000)));
            return;
        }
        if (jobs.size() + timerRunning.size() >= maxJobs) {
            int position;
            synchronized (queue) {
                position = queue.size() >= maxJobs * 4 ? -1 : 0;
                if (position == 0) { queue.put(player.getUniqueId(), player.getWorld().getUID()); position = queue.size(); }
            }
            if (position < 0) { lang.send(player, "busy"); return; }
            lang.send(player, "photo-queued", "position", position);
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        String effective = effectiveFormat(player, held);
        String requested = formatOf(held);
        if (!effective.equals(requested) && !requested.equals(formatWarnings.put(player.getUniqueId(), requested))) {
            describe(held, player);
            lang.send(player, "format-fallback", "format", effective);
            return;
        }
        if (effective.equals(requested)) formatWarnings.remove(player.getUniqueId());
        int[] format = Format.parse(effective);
        int cost = format[0] * format[1];
        boolean free = film == null || player.getGameMode() == GameMode.CREATIVE;
        if (!free && !player.getInventory().containsAtLeast(new ItemStack(film), cost)) {
            shortage(player, cost);
            return;
        }
        if (!on(Feature.SAVED_PHOTOS) && !acceptsTemporary && !free) {
            core.dialogs().confirm(host, player, lang.ref("photo-name"), lang.plain(player, "temporary-photo"),
                    () -> {
                        if (isCamera(player.getInventory().getItemInMainHand()) && flags.mayTakePhoto(player)) shoot(player, true);
                    }, () -> {}, who -> who.isOnline() && on(Feature.CAMERA));
            return;
        }
        lastShot.put(player.getUniqueId(), now);
        int timer = timerOf(player.getInventory().getItemInMainHand());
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
        preference(player, "timer-pending", true, false);
        int[] left = {seconds};
        core.compat().platform().sendActionBar(player, lang.component(player, "timer-countdown", "seconds", Integer.toString(left[0])));
        player.playSound(eye, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.6f);
        org.bukkit.scheduler.BukkitTask[] handle = new org.bukkit.scheduler.BukkitTask[1];
        // on the player's thread (Folia); stops by itself when the player leaves
        handle[0] = tasks.entityTimer(player, 20L, 20L, () -> {
            org.bukkit.scheduler.BukkitTask task = handle[0];
            if (timerRunning.get(id) != reservation) { task.cancel(); return; }
            left[0]--;
            Player now = Bukkit.getPlayer(id);
            if (now == null || !now.getWorld().equals(eye.getWorld())) {
                timerRunning.remove(id);
                task.cancel();
                if (now != null) { preference(now, "timer-pending", false, false); lang.send(now, "timer-cancelled"); }
                return;
            }
            if (left[0] > 0) {
                core.compat().platform().sendActionBar(now, lang.component(now, "timer-countdown", "seconds", Integer.toString(left[0])));
                now.playSound(eye, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, left[0] <= 2 ? 2.0f : 1.6f);
                return;
            }
            timerRunning.remove(id);
            task.cancel();
            preference(now, "timer-pending", false, false);
            if (!on(Feature.CAMERA) || !now.hasPermission("vystormsnapshot.use") || !flags.mayTakePhoto(now)) { lang.send(now, "timer-cancelled"); return; }
            capture(now, eye, camera, format, true);
        });
    }

    /** Takes the photo from {@code eye} with the settings of {@code camera}; {@code timed} keeps the photographer in it. */
    private void capture(Player player, Location eye, ItemStack camera, int[] format, boolean timed) {
        int cost = format[0] * format[1];
        UUID ticket;
        if (film != null && player.getGameMode() != GameMode.CREATIVE) {
            ItemStack payment = new ItemStack(film, cost);
            if (!player.getInventory().containsAtLeast(payment, cost)) { shortage(player, cost); return; }
            try { ticket = pickup.reserve(player.getUniqueId(), film.name(), cost); }
            catch (IOException failure) { pickupError(player, failure); return; }
            player.getInventory().removeItem(payment);
        } else ticket = null;
        // telephoto while looking through the spyglass
        boolean zoomed = false;
        if (!timed && on(Feature.TELEPHOTO)) {
            try {
                var active = player.getItemInUse();
                zoomed = player.isHandRaised() && active != null && active.getType() == Material.SPYGLASS;
            } catch (LinkageError olderApi) { zoomed = false; }
        }
        double angle = zoomed ? zoomFov : fov;
        // selfie: sneaking turns the camera around, three blocks in front of the face
        boolean turned = !timed && selfie && (preference(player, "selfie-mode", false) || (player.isSneaking() && preference(player, "sneak-selfie", true)));
        var cameraAt = eye.clone();
        if (turned) {
            cameraAt = Format.selfie(eye);
        }
        // Folia: a self-timer camera the player walked far away from is in another region; it is not read or heard there
        boolean here = owns(eye);
        boolean dark = here && eye.getBlock().getLightLevel() < 8;
        double flashUsed = dark ? flashRange : 0;
        if (on(Feature.SHUTTER_SOUND)) {
            if (here) eye.getWorld().playSound(eye, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.8f, 1.8f);
            else player.playSound(player.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.8f, 1.8f);
        }
        var flash = eye.clone().add(eye.getDirection().multiply(0.6));
        if (flashUsed > 0) try { eye.getWorld().spawnParticle(Particle.FLASH, flash, 1, 0, 0, 0, 0, org.bukkit.Color.WHITE); }
        catch (IllegalArgumentException noColour) { eye.getWorld().spawnParticle(Particle.FLASH, flash, 1, 0, 0, 0, 0); }
        UUID photographer = player.getUniqueId();
        String name = player.getName();
        String world = eye.getWorld().getName();
        String where = showLocation ? eye.getBlockX() + " " + eye.getBlockY() + " " + eye.getBlockZ() + " · " + Format.facing(eye.getYaw()) : "";
        int tilesX = format[0], tilesY = format[1];
        Quality chosen = qualityOf(camera);
        Quality quality = Quality.fitting(chosen, (long) tilesX * tilesY * Optics.SIZE * Optics.SIZE, maxSamples);
        PhotoJob job = dithered(new PhotoJob(cameraAt, turned || timed ? null : player, player, angle, distance, tilesX, tilesY, flashUsed, styleOf(camera), frameOf(camera),
                blockTextures,playerSkins?assets:null, quality,
                pixels -> later(this, () -> deliver(ticket, photographer, name, world, where, pixels, tilesX, tilesY))));
        jobs.add(job);
        developingPlayers.put(job, photographer);
        core.compat().platform().sendActionBar(player, quality == chosen ? lang.component(player, "developing")
                : lang.component(player, "developing-lowered", "quality", lang.plain(player, "quality-" + quality.id)));
        textureHint(player);
    }

    String formatOf(ItemStack camera) {
        if (camera == null || !camera.hasItemMeta()) return "1x1";
        return camera.getItemMeta().getPersistentDataContainer().getOrDefault(formatKey, PersistentDataType.STRING, "1x1");
    }

    /** {@code /snapshot format <WxH>} on the camera in hand. */
    void setFormat(Player player, String[] args) {
        if (off(player, Feature.BIG_PHOTOS)) return;
        ItemStack camera = player.getInventory().getItemInMainHand();
        if (!isCamera(camera)) { lang.send(player, "hold-camera"); return; }
        if (args.length < 2 || !formats(player).contains(args[1].toLowerCase(Locale.ROOT))) {
            lang.send(player, "usage-format", "formats", String.join(", ", formats(player)));
            return;
        }
        String chosen = args[1].toLowerCase(Locale.ROOT);
        core.compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(formatKey, PersistentDataType.STRING, chosen));
        describe(camera, player);
        int[] size = Format.parse(chosen);
        lang.send(player, "format-set", "format", chosen, "maps", Integer.toString(size[0] * size[1]));
    }

    void openAlbum(Player player, int page) {
        if (on(Feature.ALBUM)) collectPrints(player);
        openAlbum(player, page, null);
    }

    void openAlbum(Player player, int page, String world) {
        openAlbum(player, page, world, null);
    }

    void openAlbum(Player player, int page, String world, String query) {
        if (query != null ? off(player, Feature.SEARCH) || needs(player, Feature.ALBUM) : off(player, Feature.ALBUM)) return;
        if (openPanel(player, "album", page, world, query, null, null, false)) return;
        openAlbumChest(player, page, world, query);
    }

    List<Album.Entry> ownShots(Player player) { return album.shots(player.getUniqueId(), null, null); }

    void preview(Player player, int map, java.util.function.Predicate<Player> access, Runnable back) {
        if (!access.test(player)) return;
        var photo = album.entry(map);
        List<Integer> ids = album.set(map);
        int across = photo != null && photo.width() > 0 && ids.size() % photo.width() == 0 ? photo.width() : ids.size();
        if (!assets.background(() -> {
            try {
                var image = store.preview(ids, across);
                var body = Component.text();
                for (int y = 0; y < image.length; y++) {
                    if (y > 0) body.append(Component.newline());
                    for (int rgb : image[y]) body.append(Component.text("█", net.kyori.adventure.text.format.TextColor.color(rgb)));
                }
                nextTick(this, player, () -> {
                    if (!player.isOnline() || !access.test(player)) return;
                    var button = new DialogButton(lang.component(player, "collections.back"), (who, response) -> back.run());
                    core.dialogs().open(host, player, new DialogRequest(lang.component(player, "photo-name"),
                            List.of(Vystorm.vystorm_core.compat.dialog.DialogBody.plainMessage(body.build(), 400)),
                            List.of(), List.of(button), access, back));
                });
            } catch (IOException failure) {
                nextTick(this, player, () -> { if (player.isOnline()) lang.send(player, "missing-tile", "map", map); });
            }
        })) lang.send(player, "busy");
    }

    void tiles(Player player, int map, int page, Runnable back) { album.tiles(this, lang, player, map, page, back); }

    void openAlbumChest(Player player, int page, String world, String query) {
        var inventory = album.menu(lang, player, page, galleryOn(player) ? gallery : null, world, query, postcardsOn(player), captionsOn(), n -> price(player, n));
        album.footer(inventory, this, lang, player);
        player.openInventory(inventory);
    }

    void openHub(Player player) {
        try { core.gui().hub().open(player, null); }
        catch (LinkageError olderCore) { community(player); }
    }

    void community(Player player) {
        core.gui().openDirectory(player, 0, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.COMMUNITY.group());
    }

    void pickAlbumWorld(Player player, String query, Runnable back) {
        if (!off(player, Feature.ALBUM)) album.worldPicker(this, lang, player, query, back, 0);
    }

    void searchAlbum(Player player, String world, String query, Runnable back) {
        if (!off(player, Feature.SEARCH)) prompt(player, "panel.search", query, "/snapshot search TEXT",
                text -> openAlbum(player, 0, world, text.isBlank() ? null : text.strip()), back);
    }

    List<String> albumWorlds(Player player) { return album.worlds(player.getUniqueId()); }

    // --- gallery ---

    boolean galleryOn(Player player) { return galleryEnabled && gallery.broken() == null && player.hasPermission("vystormsnapshot.gallery"); }

    boolean galleryPrints() { return galleryPrints; }

    Album.Entry albumEntry(int map) { return album.entry(map); }

    List<Integer> photoSet(int map) { return album.set(map); }

    void openGallery(Player player, int page, boolean top, UUID onlyBy, String onlyName) {
        if (openPanel(player, "gallery", page, null, null, onlyBy, onlyName, top)) return;
        openGalleryChest(player, page, top, onlyBy, onlyName);
    }

    void openGalleryChest(Player player, int page, boolean top, UUID onlyBy, String onlyName) {
        if (galleryEnabled && gallery.broken() != null && player.hasPermission("vystormsnapshot.gallery")) {
            lang.send(player, player.hasPermission("vystormsnapshot.gallery.moderate") ? "gallery-broken-admin" : "gallery-broken", "file", gallery.broken());
            return;
        }
        if (!galleryEnabled) { lang.send(player, "feature-off"); return; }
        if (!galleryOn(player)) { lang.send(player, "denied"); return; }
        player.openInventory(gallery.menu(this, lang, player, page, top, onlyBy, onlyName));
    }

    /** Publish the whole photo, including when a tile other than the first was selected. */
    void publish(Player player, int map) {
        int first = album.set(map).getFirst();
        Album.Entry entry = album.entry(first);
        if (entry == null || !entry.photographer().equals(player.getUniqueId())) return;
        if (!galleryOn(player) || gallery.shown(first)) return;
        if (gallery.hold(first) != null) { lang.send(player, "gallery-held", "reason", gallery.hold(first)); return; }
        if (galleryMax > 0 && gallery.count(player.getUniqueId()) >= galleryMax) {
            core.compat().platform().sendActionBar(player, lang.component(player, "gallery-full", "max", Integer.toString(galleryMax)));
            return;
        }
        gallery.publish(first, player.getUniqueId(), player.getName(), LocalDate.now().toString(), System.currentTimeMillis());
        core.compat().platform().sendActionBar(player, lang.component(player, "gallery-published"));
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_FRAME_ADD_ITEM, 0.8f, 1.2f);
    }

    void chestPublish(Player player, int map, Runnable back) {
        int first = album.set(map).getFirst();
        if (gallery.shown(first)) confirmUnpublish(player, first, back);
        else { publish(player, first); back.run(); }
    }

    void confirmUnpublish(Player player, int map, Runnable back) {
        Gallery.Exhibit shown = gallery.exhibit(map);
        if (shown == null || !galleryOn(player) || !(shown.photographer.equals(player.getUniqueId())
                || player.hasPermission("vystormsnapshot.gallery.moderate"))) return;
        int likes = shown.likes.size();
        core.dialogs().confirm(host, player, lang.ref("panel.unpublish"), lang.plain(player, "qol.lose-likes", "count", likes),
                () -> {
                    if (galleryOn(player) && gallery.exhibit(map) == shown) {
                        if (shown.likes.size() != likes) { confirmUnpublish(player, map, back); return; }
                        unpublish(player, map);
                    }
                    back.run();
                }, back, this::galleryOn);
    }

    /** Shift-right-click in the gallery: the photographer or a moderator takes a photo down. */
    void unpublish(Player player, int map) {
        Gallery.Exhibit exhibit = gallery.exhibit(map);
        if (exhibit == null) return;
        if (!exhibit.photographer.equals(player.getUniqueId()) && !player.hasPermission("vystormsnapshot.gallery.moderate")) return;
        if (!exhibit.photographer.equals(player.getUniqueId())) {
            prompt(player, "moderation-reason", "", "", reason -> {
                if (!PhotoCollections.validText(reason, 120) || gallery.exhibit(map) != exhibit
                        || !player.hasPermission("vystormsnapshot.gallery.moderate")) return;
                if (!contest.withdraw(map) || !gallery.moderate(map, reason.strip())) { lang.send(player, "storage-error"); return; }
                core.message().inbox().send(host, exhibit.photographer, "photo-removed", "map", map);
                lang.send(player, "gallery-taken-down");
            }, () -> {});
            return;
        }
        boolean entered = contest != null && contest.entries().stream().anyMatch(e -> e.map == map);
        if (entered && !contest.withdraw(map)) { lang.send(player, "storage-error"); return; }
        gallery.remove(map);
        if (entered) lang.send(player, "entry-withdrawn", "map", map);
        core.compat().platform().sendActionBar(player, lang.component(player, "gallery-taken-down"));
    }

    // ---- photo contest ----

    boolean contestEnabled() { return on(Feature.CONTEST) && host.getConfig().getBoolean(Feature.CONTEST.path, true); }

    boolean activeContest() { return contestEnabled() && contest.running(System.currentTimeMillis()); }

    String contestTitle(CommandSender sender) {
        if (contest.theme() == null) return lang.plain(sender, "commands.snapshot.sub.contest.description");
        long minutes = Math.max(0, (contest.ends() - System.currentTimeMillis() + 59_999) / 60_000);
        return lang.plain(sender, "contest.title", "theme", contest.theme(), "time", duration(minutes));
    }

    /** "2 h 15 min", "45 min". */
    static String duration(long minutes) {
        long h = minutes / 60, m = minutes % 60;
        return h > 0 ? h + " h" + (m > 0 ? " " + m + " min" : "") : m + " min";
    }

    void openContest(Player player) {
        if (openPanel(player, "contest", 0, null, null, null, null, false)) return;
        openContestChest(player);
    }

    void openContestChest(Player player) { openContestChest(player, 0); }

    void openContestChest(Player player, int page) {
        if (!contestEnabled()) { lang.send(player, "feature-off"); return; }
        long now = System.currentTimeMillis();
        if (!contest.running(now)) {
            var last = contest.last();
            if (last.isPresent() && last.get().map() >= 0) lang.send(player, "contest.none-last", "theme", last.get().theme(), "player", last.get().name(), "votes", last.get().votes());
            else lang.send(player, "contest.none");
            return;
        }
        player.openInventory(ContestMenu.entries(core.compat().platform(), this, lang, player, contest, page));
    }

    void openContestPicker(Player player) {
        if (!galleryOn(player)) { lang.send(player, "gallery-required"); return; }
        if (openPanel(player, "contest-picker", 0, null, null, null, null, false)) return;
        openContestPickerChest(player);
    }

    void openContestPickerChest(Player player) { openContestPickerChest(player, 0); }

    void openContestPickerChest(Player player, int page) {
        if (!galleryOn(player)) { lang.send(player, "gallery-required"); return; }
        if (!activeContest()) { openContest(player); return; }
        List<Integer> own = new ArrayList<>();
        for (Gallery.Exhibit e : gallery.order(false, player.getUniqueId())) own.add(e.map);
        if (own.isEmpty()) { player.closeInventory(); lang.send(player, "contest.no-photos"); return; }
        player.openInventory(ContestMenu.picker(core.compat().platform(), this, lang, player, own, page));
    }

    void contestEnter(Player player, int map) { contestEnter(player, map, true); }

    String contestEnter(Player player, int map, boolean reopen) {
        if (!galleryOn(player) || !activeContest()) { lang.send(player, "contest.enter-closed"); return "closed"; }
        Gallery.Exhibit exhibit = gallery.exhibit(map);
        if (exhibit == null || !exhibit.photographer.equals(player.getUniqueId())) return "taken";
        PhotoContest.Entry old = contest.entries().stream().filter(e -> e.photographer.equals(player.getUniqueId())).findFirst().orElse(null);
        if (old != null && old.map != map) {
            long round = contest.round();
            int votes = old.votes.size();
            core.dialogs().confirm(host, player, lang.ref("contest.enter-button"),
                    lang.plain(player, "replace-entry", "map", old.map, "votes", votes),
                    () -> {
                        if (!activeContest() || !galleryOn(player) || gallery.exhibit(map) != exhibit || contest.round() != round) return;
                        if (!contest.entries().contains(old) || old.votes.size() != votes) { contestEnter(player, map, true); return; }
                        saveEntry(player, map, true);
                    }, () -> openContestPicker(player), this::galleryOn);
            return "pending";
        }
        return saveEntry(player, map, reopen);
    }

    private String saveEntry(Player player, int map, boolean reopen) {
        String result = contest.enter(map, player.getUniqueId(), player.getName(), System.currentTimeMillis());
        lang.send(player, result.equals("unavailable") ? "storage-error" : "contest.enter-" + result);
        if (reopen) openContest(player);
        return result;
    }

    String contestVote(Player player, int map) {
        String result = contest.vote(map, player.getUniqueId(), System.currentTimeMillis());
        if (result.equals("voted")) player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
        else core.compat().platform().sendActionBar(player, lang.component(player, result.equals("unavailable") ? "storage-error" : "contest.vote-" + result));
        return result;
    }

    /** {@code /snapshot contest start <hours> <theme>} and {@code /snapshot contest end}. */
    void contestAdmin(CommandSender sender, String action, String hours, String theme) {
        if (!contestEnabled()) { lang.send(sender, "feature-off"); return; }
        if ("end".equals(action)) {
            requestContestEnd(sender, hours);
            return;
        }
        double h;
        try { h = Double.parseDouble(hours == null ? "" : hours.replace(',', '.')); } catch (NumberFormatException bad) { h = -1; }
        String clean = theme == null ? "" : theme.replace('§', '&').strip();
        if (h < 0.25 || h > 24 * 14 || clean.isEmpty() || clean.length() > 48) { lang.send(sender, "contest.start-usage"); return; }
        if (!galleryEnabled || gallery.broken() != null) { lang.send(sender, "gallery-required"); return; }
        if (!contest.start(clean, System.currentTimeMillis(), (long) (h * 3_600_000L))) { lang.send(sender, contest.theme() == null ? "storage-error" : "contest.already"); return; }
        for (Player online : Bukkit.getOnlinePlayers()) if (online.hasPermission("vystormsnapshot.use"))
            lang.send(online, "contest.started", "theme", clean, "time", duration(Math.round(h * 60)));
        if (!(sender instanceof Player)) lang.send(sender, "contest.started", "theme", clean, "time", duration(Math.round(h * 60)));
    }

    private void requestContestEnd(CommandSender sender, String confirmation) {
        if (contest.theme() == null) { lang.send(sender, "contest.none"); return; }
        long round = contest.round();
        if (sender instanceof Player player) {
            core.dialogs().confirm(host, player, lang.ref("qol.end"), contestTitle(sender),
                    () -> settleConfirmedContest(player, round), () -> {},
                    who -> who.hasPermission("vystormsnapshot.admin") && contestEnabled());
        } else if ("confirm".equalsIgnoreCase(confirmation) && Objects.equals(pendingContestEnds.remove(sender.getName()), round)) {
            settleConfirmedContest(sender, round);
        } else {
            pendingContestEnds.put(sender.getName(), round);
            lang.send(sender, "qol.end-console", "contest", contestTitle(sender));
        }
    }

    private void settleConfirmedContest(CommandSender sender, long round) {
        if (!sender.hasPermission("vystormsnapshot.admin") || !contestEnabled() || contest.round() != round) return;
        PhotoContest.Result result = finishContest();
        if (result == null) { lang.send(sender, "storage-error"); return; }
        if (!(sender instanceof Player) && result != null) lang.send(sender, result.map() < 0 ? "contest.ended-empty" : "contest.winner",
                "theme", result.theme(), "player", result.name(), "votes", result.votes());
    }

    private void contestTick() { if (contest != null && contestEnabled() && contest.due(System.currentTimeMillis())) finishContest(); }

    /** Closes the contest, announces the winner (chat, Core news) and pays the reward. */
    private PhotoContest.Result finishContest() {
        pendingContestEnds.clear();
        int award = contest.entries().isEmpty() ? 0 : Math.clamp(host.getConfig().getInt("contest.reward-xp", 100), 0, 100_000);
        var entrants = contest.entries().stream().map(e -> e.photographer).collect(java.util.stream.Collectors.toSet());
        PhotoContest.Result result = contest.close(award);
        if (result == null) return null;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!entrants.contains(online.getUniqueId()) && !preference(online, "contest-news", false)
                    && !(result.map() >= 0 && on(Feature.PUBLIC_RESULTS) && online.hasPermission("vystormsnapshot.use"))) continue;
            if (result.map() < 0) lang.send(online, "contest.ended-empty", "theme", result.theme());
            else lang.send(online, "contest.winner", "theme", result.theme(), "player", result.name(), "votes", result.votes());
        }
        if (result.map() < 0) return result;
        if (on(Feature.PUBLIC_RESULTS)) try {
            core.message().news().post(host, lang.plain(Bukkit.getConsoleSender(), "contest.news-title", "theme", result.theme()),
                    lang.plain(Bukkit.getConsoleSender(), "contest.news-text", "player", result.name(), "votes", result.votes()));
        } catch (RuntimeException noNews) { host.getLogger().fine("Contest news not posted: " + noNews); }
        Player winner = Bukkit.getPlayer(result.photographer());
        if (winner != null) onThread(this, winner, () -> { // the experience on the winner's thread (Folia)
            int xp = contest.claimXp(winner.getUniqueId());
            if (xp > 0) winner.giveExp(xp);
        });
        for (String command : host.getConfig().getStringList("contest.reward-commands")) {
            String line = command.replace("{player}", result.name()).strip();
            if (line.startsWith("/")) line = line.substring(1);
            if (line.isEmpty()) continue;
            if (tasks != null) tasks.console(line); // through Core: the global thread on Folia
            else host.getServer().dispatchCommand(host.getServer().getConsoleSender(), line);
        }
        if (winner == null) core.message().inbox().send(host, result.photographer(), "contest.won-inbox", "theme", result.theme(), "votes", result.votes());
        return result;
    }

    void like(Player player, int map) {
        Gallery.Like result = gallery.like(map, player.getUniqueId());
        if (result == Gallery.Like.LIKED) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.6f);
            Gallery.Exhibit exhibit = gallery.exhibit(map);
            if (!exhibit.notified.add(player.getUniqueId())) return;
            if (pendingLikes.merge(map, 1, Integer::sum) == 1) tasks.later(100L, () -> {
                Integer count = pendingLikes.remove(map);
                Player photographer = Bukkit.getPlayer(exhibit.photographer);
                if (count != null && gallery.exhibit(map) == exhibit && photographer != null && preference(photographer, "like-alerts", true))
                    core.compat().platform().sendActionBar(photographer, lang.component(photographer, "likes-summary", "count", count, "map", map));
            });
        } else if (result == Gallery.Like.OWN) {
            core.compat().platform().sendActionBar(player, lang.component(player, "gallery-own"));
        }
    }

    /** Shift-click in the gallery: a print of the whole photo, one film per map like a reprint. */
    void galleryPrint(Player player, int map) {
        if (galleryPrints && gallery.shown(map)) reprint(player, map, true);
    }

    /** Reprint from the album: one film per map, free in creative. {@code whole}: every map of a big photo. */
    void reprint(Player player, int mapId, boolean whole) {
        planReprint(player, mapId, whole, null);
    }

    private void planReprint(Player player, int mapId, boolean whole, List<Integer> approved) {
        Album.Entry source = album.entry(mapId);
        if (source == null) { lang.send(player, "missing-tile", "map", mapId); return; }
        int[] tile = whole ? source.tileNumbers() : null;
        int first = tile == null ? mapId : mapId - tile[0] + 1;
        int total = tile == null ? 1 : tile[1];
        List<Integer> copies = new ArrayList<>();
        List<Integer> missing = new ArrayList<>();
        for (int part = 0; part < total; part++) {
            int id = first + part;
            Album.Entry entry = album.entry(id);
            if (entry == null || !entry.photographer().equals(source.photographer())
                    || (tile != null && !entry.part().equals((part + 1) + "/" + total)) || Bukkit.getMap(id) == null
                    || !java.nio.file.Files.isRegularFile(store.file(id)))
                missing.add(id);
            else copies.add(id);
        }
        if (!missing.isEmpty() && !copies.equals(approved)) {
            lang.send(player, "missing-tile", "map", missing.toString());
            if (!copies.isEmpty()) core.dialogs().confirm(host, player, lang.ref("panel.print"),
                    lang.plain(player, "partial-print", "count", copies.size(), "total", total),
                    () -> {
                        boolean allowed = source.photographer().equals(player.getUniqueId()) ||
                                (galleryOn(player) && galleryPrints && gallery.shown(first)) ||
                                (on(Feature.COLLECTIONS) && collections.data.visible(player.getUniqueId()).stream().anyMatch(c -> c.photos().contains(first)));
                        if (allowed) planReprint(player, mapId, whole, copies);
                    }, () -> {}, Player::isOnline);
            return;
        }
        if (approved != null && !approved.equals(copies)) { reprint(player, mapId, whole); return; }
        if (copies.isEmpty()) return;
        int cost = copies.size();
        boolean free = film == null || player.getGameMode() == GameMode.CREATIVE;
        if (!free && !player.getInventory().containsAtLeast(new ItemStack(film), cost)) {
            shortage(player, cost);
            return;
        }
        try { pickup.finish(player.getUniqueId(), null, copies); }
        catch (IOException failure) { pickupError(player, failure); return; }
        if (!free) player.getInventory().removeItem(new ItemStack(film, cost));
        collectPrints(player);
        player.playSound(player.getLocation(), Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.8f, 1.2f);
    }

    private void pickupError(Player player, IOException failure) {
        host.getLogger().log(Level.WARNING, "Could not update photo pickup", failure);
        if (player != null) lang.send(player, "storage-error");
    }

    private void collectPrints(Player player) {
        try {
            var claim = pickup.collect(player, id -> {
                MapView view = Bukkit.getMap(id);
                return view == null ? null : Album.icon(core.compat().platform(), view, album.entry(id), lang, player);
            });
            if (claim.film() > 0) lang.send(player, "film-refund", "count", claim.film());
            if (claim.remainingFilm() > 0) lang.send(player, "film-waiting", "count", claim.remainingFilm());
            if (claim.waiting() > 0) lang.send(player, "prints-waiting", "count", claim.waiting());
        } catch (IOException failure) { pickupError(player, failure); }
    }

    private void finishWrites() {
        for (Saving photo : List.copyOf(saving)) {
            if (photo.writes().stream().anyMatch(write -> !write.isDone())) continue;
            if (!saving.remove(photo)) continue;
            photo.finish().accept(photo.writes().stream().allMatch(write -> !write.isCompletedExceptionally() && write.getNow(false)));
        }
    }

    /**
     * Folia: every photo develops on the thread of the region its camera stands in, one step at a time; the global
     * clock only hands the steps out. Rays into another region end there (they show the sky).
     */
    private void workOnRegions() {
        int left = Math.max(1, jobs.size());
        int rows = Math.max(1, rowsPerTick / left);
        long budget = (long) (tickBudgetMs * 1_000_000) / left;
        for (PhotoJob job : List.copyOf(jobs)) {
            if (!stepping.add(job)) continue;
            tasks.region(job.at(), () -> {
                boolean finished;
                long now = System.nanoTime();
                try { finished = job.step(now + budget, (long) rows * job.width(), palette); }
                catch (RuntimeException failure) {
                    host.getLogger().log(Level.WARNING, "A photo could not be developed", failure);
                    finished = true;
                }
                boolean done = finished;
                later(this, () -> {
                    stepping.remove(job);
                    if (done) {
                        developingPlayers.remove(job);
                        jobs.remove(job);
                        remember(job);
                        return;
                    }
                    UUID owner = developingPlayers.get(job);
                    int percent = owner == null ? -1 : job.progress(System.nanoTime());
                    Player player = percent < 0 ? null : Bukkit.getPlayer(owner);
                    if (player != null) core.compat().platform().sendActionBar(player, lang.component(player, "developing").append(Component.text(" " + percent + "%")));
                });
            });
        }
    }

    private void work() {
        finishWrites();
        Map.Entry<UUID, UUID> next = null;
        synchronized (queue) {
            if (!queue.isEmpty() && jobs.size() + timerRunning.size() < maxJobs) next = queue.pollFirstEntry();
        }
        if (next != null) {
            Player player = Bukkit.getPlayer(next.getKey());
            UUID world = next.getValue();
            // the queued photo is taken on the player's thread (Folia)
            if (player != null) onThread(this, player, () -> {
                if (player.isOnline() && player.getWorld().getUID().equals(world) && on(Feature.CAMERA)
                        && isCamera(player.getInventory().getItemInMainHand()) && flags.mayTakePhoto(player)) shoot(player);
            });
        }
        if (jobs.isEmpty()) return;
        if (Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded() && tasks != null) { workOnRegions(); return; }
        // two limits per tick for all photos together: rows-per-tick picture rows (as before 1.23.0, shared between the
        // photos) and render-milliseconds-per-tick of server time, split evenly between the photos in progress
        int budget = rowsPerTick;
        long deadline = System.nanoTime() + (long) (tickBudgetMs * 1_000_000);
        int left = jobs.size();
        Iterator<PhotoJob> iterator = List.copyOf(jobs).iterator();
        while (iterator.hasNext() && budget > 0) {
            PhotoJob job = iterator.next();
            long now = System.nanoTime();
            if (now >= deadline) break;
            int rows = Math.max(1, budget / left);
            boolean finished = job.step(now + (deadline - now) / left, (long) rows * job.width(), palette);
            budget -= rows;
            left = Math.max(1, left - 1);
            if (!finished && developingPlayers.containsKey(job)) {
                int percent = job.progress(now);
                if (percent >= 0) {
                    Player owner = Bukkit.getPlayer(developingPlayers.get(job));
                    if (owner != null) core.compat().platform().sendActionBar(owner, lang.component(owner, "developing").append(Component.text(" " + percent + "%")));
                }
            }
            if (finished) {
                developingPlayers.remove(job);
                jobs.remove(job);
                remember(job);
            }
        }
    }

    private PhotoJob dithered(PhotoJob job) { return dithering ? job : job.withoutDithering(); }

    /** Keeps the numbers of a finished photo for /snapshot status (the last five). */
    private void remember(PhotoJob job) {
        long seconds10 = (System.nanoTime() - job.started()) / 100_000_000L;
        recentRenders.addFirst(new String[]{(job.width() / Optics.SIZE) + "x" + (job.height() / Optics.SIZE), job.quality().id,
                String.format(Locale.ROOT, "%,d", job.rays()), String.format(Locale.ROOT, "%.1f", job.nanos() / 1e6),
                Integer.toString(job.steps()), (seconds10 / 10) + "." + (seconds10 % 10),
                String.format(Locale.ROOT, "%.2f", job.nanos() / 1e6 / Math.max(1, job.steps())),
                String.format(Locale.ROOT, "%.1f", job.deliverNanos() / 1e6)});
        while (recentRenders.size() > 5) recentRenders.removeLast();
    }

    private void deliver(UUID ticket, UUID photographer, String name, String worldName, String where, byte[] pixels, int tilesX, int tilesY) {
        var writes = new ArrayList<CompletableFuture<Boolean>>();
        Player player = Bukkit.getPlayer(photographer);
        var world = player != null ? player.getWorld() : Bukkit.getWorld(worldName);
        if (world == null) world = Bukkit.getWorlds().getFirst();
        List<Integer> photos = new ArrayList<>();
        List<Album.Entry> entries = new ArrayList<>();
        String date = LocalDate.now().toString();
        for (int ty = 0; ty < tilesY; ty++) for (int tx = 0; tx < tilesX; tx++) {
            MapView view = develop(world, Format.tile(pixels, tilesX * Optics.SIZE, tx, ty), writes);
            String part = tilesX * tilesY == 1 ? "" : (ty * tilesX + tx + 1) + "/" + (tilesX * tilesY);
            Album.Entry entry = new Album.Entry(view.getId(), photographer, name, worldName, where, date, part, "", tilesX, false);
            entries.add(entry);
            photos.add(view.getId());
        }
        saving.add(new Saving(writes, success -> finishDelivery(photographer, ticket, photos, entries, tilesX, tilesY, writes.isEmpty(), success)));
    }

    private void finishDelivery(UUID photographer, UUID ticket, List<Integer> photos, List<Album.Entry> entries,
                                int tilesX, int tilesY, boolean temporary, boolean success) {
        Player player = Bukkit.getPlayer(photographer);
        if (!success || (!temporary && !album.addAll(entries))) {
            pickup.interrupted(ticket);
            if (player != null) { lang.send(player, "storage-error"); onThread(this, player, () -> collectPrints(player)); }
            return;
        }
        try { pickup.finish(photographer, ticket, photos); }
        catch (IOException failure) { pickupError(player, failure); return; }
        if (player == null) return;
        // the prints go into the inventory on the player's thread (Folia)
        onThread(this, player, () -> finishDelivery(player, tilesX, tilesY, temporary));
    }

    private void finishDelivery(Player player, int tilesX, int tilesY, boolean temporary) {
        if (!player.isOnline()) return;
        collectPrints(player);
        if (temporary) { lang.send(player, "temporary-photo"); return; }
        core.compat().platform().sendActionBar(player, lang.component(player, tilesX * tilesY == 1 ? "done" : "done-big", "maps", Integer.toString(tilesX * tilesY), "format", tilesX + "x" + tilesY));
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.2f);
    }

    /** New locked map showing the photo; the PNG is written next to the other photos. */
    private MapView develop(org.bukkit.World world, byte[] pixels, List<CompletableFuture<Boolean>> writes) {
        MapView view = Bukkit.createMap(world);
        byte[] copy = pixels.clone();
        // saved-photos.enabled off: the photo is not written to disk and shows only until the next restart
        // 1.23.0: written by a background thread (a 6x6 photo cost about 2 s in one tick when written here)
        int id = view.getId();
        if (on(Feature.SAVED_PHOTOS)) writes.add(store.saveLater(id, copy, index -> Palette.color((byte) index).getRGB() & 0xFFFFFF,
                failure -> host.getLogger().log(Level.WARNING, "Could not save photo " + id, failure)));
        prepare(view, copy);
        return view;
    }

    private static Arg<String> captureCoordinate(String key, java.util.function.Function<Location, Number> coordinate) {
        return Arg.word(key).suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player p
                ? coordinate.apply(p.getEyeLocation()).toString() : "0"));
    }

    boolean mayOpenCapture(Player player) {
        return player.hasPermission("vystormsnapshot.use") && player.hasPermission("vystormsnapshot.admin") && on(Feature.ADMIN_PHOTOS);
    }

    void captureForm(Player player) {
        if (!mayOpenCapture(player)) { lang.send(player, "denied"); return; }
        Location eye = player.getEyeLocation();
        List<String> keys = List.of("world", "x", "y", "z", "yaw", "pitch", "format", "quality");
        List<String> defaults = List.of(eye.getWorld().getName(), Double.toString(eye.getX()), Double.toString(eye.getY()),
                Double.toString(eye.getZ()), Float.toString(eye.getYaw()), Float.toString(eye.getPitch()), "1x1", defaultQuality.id);
        List<DialogInput> inputs = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            inputs.add(DialogInput.text(key, lang.component(player, "commands.snapshot.sub.capture.args." + key))
                    .initial(defaults.get(i)).maxLength(128).build());
        }
        var submit = new DialogButton(lang.component(player, "qol.capture"), (viewer, response) -> {
            if (!mayOpenCapture(viewer)) { lang.send(viewer, "denied"); return; }
            List<String> args = new ArrayList<>(List.of("capture"));
            for (String key : keys) args.add(Objects.requireNonNullElse(response.getText(key), "").strip());
            capture(viewer, args.toArray(String[]::new));
        });
        core.dialogs().open(host, player, new DialogRequest(lang.component(player, "qol.capture"), List.of(), inputs,
                List.of(submit), this::mayOpenCapture, () -> {}));
    }

    /** Console/admin photo from any position, e.g. for spawn boards: {@code capture <world> <x> <y> <z> <yaw> <pitch>}. */
    void capture(CommandSender sender, String[] args) {
        if (off(sender, Feature.ADMIN_PHOTOS)) return;
        if (sender instanceof Player player && !flags.mayTakePhoto(player)) return;
        if (args.length < 7) { lang.send(sender, "usage-capture"); return; }
        if(jobs.size() + (timerRunning == null ? 0 : timerRunning.size()) >= maxJobs){lang.send(sender,"busy");return;}
        org.bukkit.World world = Bukkit.getWorld(args[1]);
        if (world == null) { lang.send(sender, "unknown-world", "world", args[1]); return; }
        try {
            org.bukkit.Location eye = new org.bukkit.Location(world, Double.parseDouble(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]),
                    Float.parseFloat(args[5]), Float.parseFloat(args[6]));
            if(!Double.isFinite(eye.getX())||!Double.isFinite(eye.getY())||!Double.isFinite(eye.getZ())||!Float.isFinite(eye.getYaw())||!Float.isFinite(eye.getPitch()))
                throw new NumberFormatException("Non-finite camera position");
            if(!world.isChunkLoaded(eye.getBlockX()>>4,eye.getBlockZ()>>4)){lang.send(sender,"capture-unloaded");return;}
            int[] size = args.length > 7 ? Format.parse(args[7]) : new int[]{1, 1};
            if (size == null || (args.length > 8 && Quality.parse(args[8]) == null)) {
                lang.send(sender, "capture-options");
                return;
            }
            // 1.23.0: optional quality after the format; admin photos may use any level, the per-photo cap still applies
            Player recipient = args.length > 9 ? Bukkit.getPlayerExact(args[9]) : null;
            if (args.length > 9 && recipient == null) { lang.send(sender, "unknown-player"); return; }
            UUID destination = recipient == null ? null : recipient.getUniqueId();
            Quality wanted = args.length > 8 && Quality.parse(args[8]) != null && on(Feature.PHOTO_QUALITY) ? Quality.parse(args[8]) : defaultQuality;
            Quality quality = Quality.fitting(wanted, (long) size[0] * size[1] * Optics.SIZE * Optics.SIZE, maxSamples);
            // the photo starts on the thread of the camera's place (Folia: it reads the entities there)
            atPlace(this, eye, () -> jobs.add(dithered(new PhotoJob(eye, null, null, fov, distance, size[0], size[1], 0, Style.COLOR,Style.Frame.NONE,blockTextures,playerSkins?assets:null,quality,pixels -> later(this, () -> { // the maps are made on the global thread (Folia)
                var writes = new ArrayList<CompletableFuture<Boolean>>();
                List<Integer> ids = new ArrayList<>();
                for (int ty = 0; ty < size[1]; ty++) for (int tx = 0; tx < size[0]; tx++)
                    ids.add(develop(world, Format.tile(pixels, size[0] * Optics.SIZE, tx, ty), writes).getId());
                saving.add(new Saving(writes, ok -> {
                    if (!ok) { lang.send(sender, "storage-error"); return; }
                    if (destination != null) {
                        try { pickup.finish(destination, null, ids); }
                        catch (IOException failure) { pickupError(null, failure); lang.send(sender, "storage-error"); return; }
                        Player online = Bukkit.getPlayer(destination);
                        if (online != null) onThread(this, online, () -> collectPrints(online));
                    }
                    lang.send(sender, "captured", "id", ids.getFirst(), "ids", String.join(", ", ids.stream().map(Object::toString).toList()));
                }));
            })))));
        } catch (NumberFormatException wrong) {
            lang.send(sender, "usage-capture");
        }
    }

    private void prepare(MapView view, byte[] pixels) { prepare(view, new PhotoRenderer(pixels)); }

    private void prepare(MapView view, PhotoRenderer photo) {
        for (var renderer : new ArrayList<>(view.getRenderers())) view.removeRenderer(renderer);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        view.setLocked(true);
        view.addRenderer(photo);
        attached.put(view.getId(), true);
    }

    /** A stored photo gets its renderer now; its PNG is read when a player first sees the map. */
    private void attach(MapView view) {
        if (view == null || attached.containsKey(view.getId())) return;
        int id = view.getId();
        if (!java.nio.file.Files.isRegularFile(store.file(id))) return;
        prepare(view, new PhotoRenderer(store.later(id, rgb -> palette.match(rgb),
                failure -> host.getLogger().log(Level.WARNING, "Could not load photo " + id, failure))));
    }

    @EventHandler
    public void onMapLoad(MapInitializeEvent event) { attach(event.getMap()); }

    /**
     * {@code /snapshot} as a Vystorm Core command tree: names, aliases, usage and help come from
     * {@code commands.snapshot.*} in the language files ({@code /schnappschuss galerie}, {@code /相机 相册}); English
     * always works. {@code p} may be {@code null} in tests that only inspect names and help.
     */
    static CommandSpec commandSpec(SnapshotPlugin p) {
        return CommandSpec.command("snapshot").aliases("vsnapshot")
                .permission("vystormsnapshot.use")
                .executes(ctx -> { if (ctx.sender() instanceof org.bukkit.entity.Player player) p.openAlbum(player, 0); else ctx.sender().sendMessage("/snapshot help"); })
                .sub("albums", s -> gate(s, p, Feature.COLLECTIONS).playerOnly().arg(Arg.greedy("action").optional().suggests((ctx, prefix) -> CollectionsMenu.suggestActions(prefix)))
                        .executes(ctx -> { if (!p.off(ctx.player(), Feature.COLLECTIONS)) p.collections.command(ctx.player(), ctx.get("action")); }))
                // listed while caption search is on, so that with the album off it can say which switch it needs
                .sub("search", s -> gate(s, p, Feature.SEARCH).playerOnly().arg(Arg.greedy("text"))
                        .executes(ctx -> p.openAlbum(ctx.player(), 0, null, ctx.get("text"))))
                .sub("album", s -> gate(s, p, Feature.ALBUM).playerOnly().arg(Arg.word("world").optional().suggests((ctx, prefix) -> p.albumWorlds(ctx.player())))
                        .executes(ctx -> {
                            String world = ctx.get("world");
                            if (world == null) p.openAlbum(ctx.player(), 0);
                            else p.openAlbum(ctx.player(), 0, world);
                        }))
                .sub("camera", s -> gate(s, p, Feature.CAMERA_MENU).playerOnly().arg(Arg.word("option").optional().suggests((ctx, prefix) -> List.of("swap-menu", "sneak-selfie", "selfie-mode", "like-alerts", "contest-news", "location", "pickup")))
                        .executes(ctx -> { if (ctx.get("option") == null) p.openCameraMenu(ctx.player()); else p.cameraOption(ctx.player(), ctx.get("option")); }))
                .sub("contest", s -> gate(s, p, Feature.CONTEST).executes(ctx -> { if (ctx.sender() instanceof Player viewer) p.openContest(viewer); else p.lang.send(ctx.sender(), "contest.start-usage"); })
                        .sub("start", c -> c.permission("vystormsnapshot.admin").arg(Arg.word("hours")).arg(Arg.greedy("theme"))
                                .executes(ctx -> p.contestAdmin(ctx.sender(), "start", ctx.get("hours"), ctx.get("theme"))))
                        .sub("end", c -> c.permission("vystormsnapshot.admin").arg(Arg.word("confirm").optional().suggests((ctx, prefix) -> List.of("confirm")))
                                .executes(ctx -> p.contestAdmin(ctx.sender(), "end", ctx.get("confirm"), null))))
                .sub("gallery", s -> gate(s, p, Feature.GALLERY).playerOnly().arg(Arg.playerName("player").optional())
                        .executes(ctx -> p.gallery(ctx.player(), ctx.get("player")))
                        .sub("release", c -> c.permission("vystormsnapshot.gallery.moderate").arg(Arg.word("map")).executes(ctx -> {
                            try {
                                int map = Integer.parseInt(ctx.get("map"));
                                p.lang.send(ctx.sender(), p.gallery.release(map) ? "gallery-released" : "storage-error");
                            } catch (NumberFormatException invalid) { p.lang.send(ctx.sender(), "postcard.no-photo"); }
                        })))
                .sub("format", s -> gate(s, p, Feature.BIG_PHOTOS).playerOnly().arg(Arg.word("format").optional().suggests((ctx, prefix) -> p.formats(ctx.player())))
                        .executes(ctx -> {
                            String format = ctx.get("format");
                            p.setFormat(ctx.player(), format == null ? new String[]{"format"} : new String[]{"format", format});
                        }))
                .sub("postcard", s -> gate(s, p, Feature.POSTCARDS).permission("vystormsnapshot.postcard").playerOnly().arg(Arg.playerName("player")).arg(Arg.greedy("text").optional())
                        .executes(ctx -> p.postcard(ctx.player(), ctx.get("player"), ctx.get("text"))))
                .sub("postcards", s -> gate(s, p, Feature.POSTCARDS).permission("vystormsnapshot.postcard").playerOnly().arg(Arg.word("mode").optional().suggests((ctx, prefix) -> List.of("auto", "inbox", "block", "unblock"))).arg(Arg.playerName("sender").optional())
                        .executes(ctx -> { if (ctx.get("mode") == null) p.collectPostcards(ctx.player(), true); else p.postcardMode(ctx.player(), ctx.get("mode"), ctx.get("sender")); }))
                .sub("caption", s -> gate(s, p, Feature.CAPTIONS).playerOnly().arg(Arg.greedy("text").optional())
                        .executes(ctx -> p.caption(ctx.player(), ctx.get("text"))))
                .sub("give", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin").arg(Arg.playerName("player").optional())
                        .executes(ctx -> p.give(ctx.sender(), ctx.get("player"))))
                .sub("capture-form", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin").playerOnly()
                        .executes(ctx -> p.captureForm(ctx.player())))
                .sub("capture", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin")
                        .arg(Arg.word("world").suggests((ctx, prefix) -> p.worldNames()))
                        .arg(captureCoordinate("x", Location::getX)).arg(captureCoordinate("y", Location::getY)).arg(captureCoordinate("z", Location::getZ))
                        .arg(captureCoordinate("yaw", Location::getYaw)).arg(captureCoordinate("pitch", Location::getPitch))
                        .arg(Arg.word("format").optional().suggests((ctx, prefix) -> p.formats()))
                        .arg(Arg.word("quality").optional().suggests((ctx, prefix) -> p.qualities().stream().map(q -> q.id).toList()))
                        .arg(Arg.playerName("recipient").optional())
                        .executes(ctx -> {
                            List<String> args = new ArrayList<>(List.of("capture", ctx.get("world"), ctx.get("x"), ctx.get("y"), ctx.get("z"), ctx.get("yaw"), ctx.get("pitch")));
                            if (ctx.get("format") != null) args.add(ctx.get("format"));
                            if (ctx.get("format") != null && ctx.get("quality") != null) args.add(ctx.get("quality"));
                            if (ctx.get("recipient") != null) args.add(ctx.get("recipient"));
                            p.capture(ctx.sender(), args.toArray(String[]::new));
                        }))
                .sub("textures", s -> gate(s, p, Feature.TEXTURES).permission("vystormsnapshot.admin")
                        .arg(Arg.word("source").optional().suggests((ctx, prefix) -> List.of("mojang", "own")))
                        .arg(Arg.word("confirm").optional().suggests((ctx, prefix) -> List.of("confirm")))
                        .executes(ctx -> p.textures(ctx.sender(), ctx.get("source"), ctx.get("confirm"))))
                .sub("status", s -> s.permission("vystormsnapshot.admin")
                        .arg(Arg.word("detail").optional().suggests((ctx, prefix) -> List.of("storage")))
                        .arg(Arg.word("map").optional())
                        .arg(Arg.word("action").optional().suggests((ctx, prefix) -> List.of("archive")))
                        .executes(ctx -> {
                            if (ctx.get("detail") == null) p.status(ctx.sender());
                            else if ("storage".equals(ctx.get("detail"))) p.storage(ctx.sender(), ctx.get("map"), ctx.get("action"));
                            else ctx.sender().sendMessage("/snapshot status storage [ID] [archive]");
                        }))
                .sub("reload", s -> s.permission("vystormsnapshot.admin")
                        .arg(Arg.word("store").optional().suggests((ctx, prefix) -> List.of("album", "gallery", "map")))
                        .arg(Arg.word("id").optional())
                        .executes(ctx -> {
                            if (ctx.get("store") == null) p.reload(ctx.sender());
                            else p.repair(ctx.sender(), ctx.get("store"), ctx.get("id"));
                        }))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while its switch (or camera.enabled) is off, asked at every
     * completion so a switch applies at once; it still answers the off message.
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, SnapshotPlugin p, Feature feature) {
        return p == null ? sub : sub.visibleWhen(() -> enabled(p, feature));
    }

    void reload(CommandSender sender) {
        String problem = load();
        // skins that failed are asked again at once, cached ones fetched again (a player may have changed theirs)
        if (playerSkins && assets != null) assets.refresh(Bukkit.getOnlinePlayers());
        if (problem != null) lang.send(sender, "config-error", "problem", problem);
        else lang.send(sender, "reloaded");
    }

    private void repair(CommandSender sender, String target, String id) {
        try {
            switch (target.toLowerCase(Locale.ROOT)) {
                case "album" -> album.reloadRepaired();
                case "gallery" -> gallery.reloadRepaired();
                case "map" -> {
                    int map = Integer.parseInt(id);
                    MapView view = Bukkit.getMap(map);
                    if (view == null || !java.nio.file.Files.isRegularFile(store.file(map))) { lang.send(sender, "missing-tile", "map", map); return; }
                    attached.remove(map);
                    attach(view);
                }
                default -> { sender.sendMessage("/snapshot reload album|gallery|map ID"); return; }
            }
            lang.send(sender, "reloaded");
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException | IllegalArgumentException invalid) {
            lang.send(sender, "config-error", "problem", YamlCheck.describe(invalid));
        }
    }

    private void storage(CommandSender sender, String rawMap, String action) {
        if (rawMap == null) {
            if (!assets.background(() -> {
                try {
                    var ids = store.ids();
                    long bytes = 0;
                    for (int id : ids) bytes += java.nio.file.Files.size(store.file(id));
                    long total = bytes;
                    later(this, () -> lang.send(sender, "storage-summary", "maps", ids.size(), "bytes", total));
                } catch (IOException failure) {
                    later(this, () -> lang.send(sender, "storage-error"));
                }
            })) lang.send(sender, "busy");
            return;
        }
        int map;
        try { map = Integer.parseInt(rawMap); }
        catch (NumberFormatException invalid) { lang.send(sender, "missing-tile", "map", rawMap); return; }
        if (!java.nio.file.Files.isRegularFile(store.file(map))) { lang.send(sender, "missing-tile", "map", map); return; }
        List<Integer> ids = album.set(map);
        int first = ids.getFirst();
        boolean exhibited = gallery.shown(first);
        boolean entered = contest.entries().stream().anyMatch(e -> e.map == first);
        var albums = collections.data.referencing(ids);
        String details = lang.plain(sender, "archive-preview", "maps", ids, "gallery", exhibited ? "✓" : "✗",
                "contest", entered ? "✓" : "✗", "albums", albums);
        if (!"archive".equalsIgnoreCase(action)) { sender.sendMessage(details); return; }
        Runnable archive = () -> {
            if (!sender.hasPermission("vystormsnapshot.admin")) return;
            try { store.archive(ids); lang.send(sender, "archived", "maps", ids); }
            catch (IOException failure) { host.getLogger().log(Level.WARNING, "Could not archive maps " + ids, failure); lang.send(sender, "storage-error"); }
        };
        if (sender instanceof Player p) core.dialogs().confirm(host, p, lang.ref("preview-photo"), details, archive, () -> {}, who -> who.hasPermission("vystormsnapshot.admin"));
        else archive.run();
    }

    /** {@code /snapshot gallery [player]}: everyone's photos, or one photographer's. */
    void gallery(Player player, String name) {
        if (off(player, Feature.GALLERY)) return;
        if (name == null) { openGallery(player, 0, preference(player, "gallery-top", false), null, null); return; }
        var target = core.compat().platform().getOfflinePlayerIfCached(name);
        if (target == null) { lang.send(player, "unknown-player"); return; }
        openGallery(player, 0, preference(player, "gallery-top", false), target.getUniqueId(), target.getName() == null ? name : target.getName());
    }

    /** {@code /snapshot give [player]}: a camera for the player (default: the sender). */
    void give(CommandSender sender, String name) {
        if (off(sender, Feature.ADMIN_PHOTOS)) return;
        Player target = name != null ? Bukkit.getPlayerExact(name) : sender instanceof Player self ? self : null;
        if (target == null) { lang.send(sender, "unknown-player"); return; }
        if (!target.getInventory().addItem(camera(target)).isEmpty()) { lang.send(sender, "camera-full", "player", target.getName()); return; }
        lang.send(sender, "given", "player", target.getName());
    }

    List<String> worldNames() {
        List<String> out = new ArrayList<>();
        for (org.bukkit.World world : Bukkit.getWorlds()) out.add(world.getName());
        return out;
    }
}
