package at.esoren.vystormsnapshot;

import at.esoren.vystormsnapshot.ui.AlbumChest;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.camera.internal.Style;
import at.esoren.vystormsnapshot.command.SnapshotCommand;
import at.esoren.vystormsnapshot.placeholders.SnapshotPlaceholders;
import at.esoren.vystormsnapshot.photo.CameraListener;
import at.esoren.vystormsnapshot.photo.CameraService;
import at.esoren.vystormsnapshot.photo.ContestService;
import at.esoren.vystormsnapshot.photo.GalleryService;
import at.esoren.vystormsnapshot.photo.PhotoLab;
import at.esoren.vystormsnapshot.photo.PostcardService;
import at.esoren.vystormsnapshot.photo.Shutter;
import at.esoren.vystormsnapshot.photo.SnapshotAdmin;
import at.esoren.vystormsnapshot.photo.SnapshotSettings;
import at.esoren.vystormsnapshot.photo.TextureService;
import at.esoren.vystormsnapshot.photo.storage.PhotoCollections;
import at.esoren.vystormsnapshot.photo.storage.PhotoContest;
import at.esoren.vystormsnapshot.photo.storage.PhotoPickup;
import at.esoren.vystormsnapshot.photo.storage.PhotoStore;
import at.esoren.vystormsnapshot.photo.storage.Postcards;
import at.esoren.vystormsnapshot.render.SkinCache;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.AlbumMenu;
import at.esoren.vystormsnapshot.ui.CameraMenu;
import at.esoren.vystormsnapshot.ui.CollectionsMenu;
import at.esoren.vystormsnapshot.ui.ContestMenu;
import at.esoren.vystormsnapshot.ui.Gallery;
import at.esoren.vystormsnapshot.ui.GalleryMenuEntries;
import at.esoren.vystormsnapshot.ui.SnapshotPanels;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core._uiMethods.admin.AdminAction;
import Vystorm.vystorm_core._uiMethods.admin.AdminModule;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Vystorm Snapshot: a craftable camera that turns what you see into a map. Photos render a few rows per tick, are
 * stored as PNG files and survive restarts; the photo item works in item frames like any map.
 * Server thread only. Internal, not API.
 */
public final class SnapshotPlugin {
    /** Internal, not API. */
    public final SnapshotSettings settings = new SnapshotSettings(this);
    /** Internal, not API. */
    public final TextureService textures = new TextureService(this);
    private final SnapshotAdmin admin = new SnapshotAdmin(this);
    /** Internal, not API. */
    public final PostcardService mail = new PostcardService(this);
    /** Internal, not API. */
    public final CameraService cameras = new CameraService(this);
    private final CameraListener listener = new CameraListener(this);
    /** Internal, not API. */
    public final Shutter shutter = new Shutter(this);
    private final AlbumMenu albums = new AlbumMenu(this);
    private final GalleryService communityGallery = new GalleryService(this);
    private final ContestService contests = new ContestService(this);
    /** Internal, not API. */
    public final PhotoLab lab = new PhotoLab(this);

    /** Internal, not API. */
    public final JavaPlugin host;

    /** Internal, not API. */
    public SnapshotPlugin(JavaPlugin host) { this.host = host; }

    private Lang lang;
    private SnapshotFlags flags;
    private SnapshotPanels panelMenus;
    private PhotoStore store;
    private NamespacedKey cameraKey, recipeKey;
    /** Core tasks of the plugin (null in tests that build the plugin by hand: work then runs right away). */
    private Vystorm.vystorm_core.schedule.TaskGroup tasks;

    private BukkitTask worker;
    private BukkitTask gallerySaver;
    private NamespacedKey formatKey;
    /** The Core hub; set first thing in onEnable. */
    private API core;
    private Album album;
    private Postcards postcards;
    private PhotoPickup pickup;
    private CollectionsMenu collections;
    private NamespacedKey styleKey, frameKey, timerKey, qualityKey;
    private Gallery gallery;
    private PhotoContest contest;
    /** Every feature switch as read in load(); null (= every feature at its default) until then and in tests that build the plugin by hand. */
    private Feature.Switches switches;

    /** Whether a feature (and camera.enabled) is on; static so menus and mocked plugins in tests read the real field. Internal, not API. */
    public static boolean enabled(SnapshotPlugin plugin, Feature feature) {
        Feature.Switches current = plugin == null ? null : plugin.switches;
        return current == null ? feature.defaultOn : current.on(feature);
    }

    /** Internal, not API. */
    public boolean on(Feature feature) { return enabled(this, feature); }

    /** True (and the shared off message sent) when one of the features is switched off. Internal, not API. */
    public boolean off(CommandSender sender, Feature... features) {
        for (Feature feature : features) {
            if (on(feature)) continue;
            lang.send(sender, "feature-off");
            return true;
        }
        return false;
    }

    /** True (and the switch named) when a feature this one depends on is switched off. Internal, not API. */
    public boolean needs(CommandSender sender, Feature needed) {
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
        textures.start();
        load();
        textures.requestOnlineSkins();
        host.getServer().getPluginManager().registerEvents(listener, host);
        handleSharedEvents(core.priority().stages());
        host.getServer().getPluginManager().registerEvents(new AlbumChest.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(collections, host);
        host.getServer().getPluginManager().registerEvents(new CameraMenu.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new Gallery.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new ContestMenu.Clicks(this, core.compat().inventory()), host);
        tasks.timer(1200L, 1200L, contests::contestTick);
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
        worker = core.tasks().of(host, "photo-developing").timer(1L, 1L, lab::work);
        gallerySaver = core.tasks().of(host, "gallery-save").timer(200L, 200L, gallery::flush);
        try { for (int id : store.ids()) lab.attach(Bukkit.getMap(id)); }
        catch (IOException failure) { host.getLogger().log(Level.WARNING, "Could not list stored photos", failure); }
    }

    public void onDisable() {
        if (core != null) core.admin().unregister(host);
        textures.close();
        if (worker != null) worker.cancel();
        if (gallerySaver != null) gallerySaver.cancel();
        if (gallery != null) gallery.flush();
        lab.clearJobs();
        // photos still queued for writing are written before the server goes on stopping
        if (store != null && !store.close(30_000)) host.getLogger().warning("Some photos could not be written to plugins/VystormSnapshot/photos in 30 s.");
        lab.finishWrites();
        if (recipeKey != null) Bukkit.removeRecipe(recipeKey);
    }

    /** Registers the enabled tutorial during startup or after the switch changes. Internal, not API. */
    public void registerTutorial() {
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
        core.command().register(host, lang, SnapshotCommand.commandSpec(this));
    }

    /** The namespace {@code snapshot}: album, gallery, collections, contest and the camera (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        SnapshotPlaceholders.register(registry, host, new SnapshotPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return SnapshotPlugin.this.on(feature); }
            @Override public int photos(UUID player) { return album == null ? 0 : album.of(player, null, null).size(); }
            @Override public Gallery gallery() { return gallery; }
            @Override public int galleryMax() { return settings.galleryMax(); }
            @Override public long collections(UUID player) {
                return collections == null ? 0 : collections.data.visible(player).stream().filter(c -> c.owner().equals(player)).count();
            }
            @Override public PhotoContest contest() { return contest; }
            @Override public long cooldownLeft(UUID player, long now) {
                Long last = shutter.lastShot(player);
                return last == null ? 0 : Math.max(0, settings.cooldownMillis() - (now - last));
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
     * Internal, not API.
     */
    public void applyRankings() {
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

    /** Internal, not API. */
    public boolean openPanel(Player player, String name, int page, String world, String query, UUID target, String targetName, boolean top) {
        if (panelMenus == null) return false;
        try { return panelMenus.open(player, name, page, world, query, target, targetName, top); }
        catch (RuntimeException unavailable) {
            host.getLogger().fine("Snapshot panel could not open: " + unavailable);
            return false;
        }
    }

    /** The answer of a command or menu action: the chat line's key and values; ok when something was saved or sent. Any thread. Internal, not API. */
    public record Msg(boolean ok, String key, Object... args) {}

    /** Internal, not API. */
    public void send(CommandSender sender, Msg msg) { lang.send(sender, msg.key(), msg.args()); }

    /** Internal, not API. */
    public SnapshotFlags flags() { return flags; }
    /** Internal, not API. */
    public Postcards postcards() { return postcards; }
    /** Internal, not API. */
    public PhotoPickup pickup() { return pickup; }
    public PhotoContest contest() { return contest; }
    /** Internal, not API. */
    public Vystorm.vystorm_core.schedule.TaskGroup tasks() { return tasks; }
    /** Internal, not API. */
    public Feature.Switches switches() { return switches; }
    /** Internal, not API. */
    public NamespacedKey cameraKey() { return cameraKey; }
    /** Internal, not API. */
    public NamespacedKey recipeKey() { return recipeKey; }
    /** Internal, not API. */
    public NamespacedKey formatKey() { return formatKey; }
    /** Internal, not API. */
    public NamespacedKey styleKey() { return styleKey; }
    /** Internal, not API. */
    public NamespacedKey frameKey() { return frameKey; }
    /** Internal, not API. */
    public NamespacedKey timerKey() { return timerKey; }
    /** Internal, not API. */
    public NamespacedKey qualityKey() { return qualityKey; }
    /** Internal, not API. */
    public void switches(Feature.Switches value) { switches = value; }
    /** Internal, not API. */
    public void flags(SnapshotFlags value) { flags = value; }
    /** Internal, not API. */
    public void forgetPanels(UUID id) { if (panelMenus != null) panelMenus.forget(id); }
    /** Internal, not API. */
    public API core() { return core; }
    /** Internal, not API. */
    public Album album() { return album; }
    /** Internal, not API. */
    public PhotoStore store() { return store; }
    /** Internal, not API. */
    public SkinCache skins() { return textures.skins(); }
    /** Internal, not API. */
    public boolean galleryEnabled() { return settings.galleryEnabled(); }
    /** Internal, not API. */
    public void collectPrints(Player player) { lab.collectPrints(player); }
    /** Internal, not API. */
    public void prompt(Player player, String key, String initial, String command, java.util.function.Consumer<String> submit, Runnable cancel) {
        mail.prompt(player, key, initial, command, submit, cancel);
    }
    /** Internal, not API. */
    public Lang language() { return lang; }
    /** Internal, not API. */
    public Gallery gallery() { return gallery; }
    /** Internal, not API. */
    public CollectionsMenu collections() { return collections; }

    /** Internal, not API. */
    public String load() { return settings.load(); }

    /** Internal, not API. */
    public void status(CommandSender sender) { textures.status(sender); }
    /** Internal, not API. */
    public void textureHint(Player player) { textures.textureHint(player); }
    /** Internal, not API. */
    public void textures(CommandSender sender, String source, String confirmation) { textures.textures(sender, source, confirmation); }

    /** Internal, not API. */
    public void captureForm(Player player) { admin.captureForm(player); }
    /** Internal, not API. */
    public void capture(CommandSender sender, String[] args) { admin.capture(sender, args); }
    /** Internal, not API. */
    public void reload(CommandSender sender) { admin.reload(sender); }
    /** Internal, not API. */
    public void repair(CommandSender sender, String target, String id) { admin.repair(sender, target, id); }
    /** Internal, not API. */
    public void storage(CommandSender sender, String rawMap, String action) { admin.storage(sender, rawMap, action); }
    /** Internal, not API. */
    public void give(CommandSender sender, String name) { admin.give(sender, name); }
    /** Internal, not API. */
    public List<String> worldNames() { return admin.worldNames(); }

    /** Internal, not API. */
    public void caption(Player player, String text) { mail.caption(player, text); }
    /** Internal, not API. */
    public boolean captionsOn() { return mail.captionsOn(); }
    /** Internal, not API. */
    public Msg caption(Player player, int map, String text) { return mail.caption(player, map, text); }
    /** Internal, not API. */
    public int captionMax() { return mail.captionMax(); }
    /** Internal, not API. */
    public void postcard(Player sender, String to, String greeting) { mail.postcard(sender, to, greeting); }
    /** Internal, not API. */
    public org.bukkit.OfflinePlayer byId(UUID id) { return mail.byId(id); }
    /** Internal, not API. */
    public boolean postcardsOn(Player player) { return mail.postcardsOn(player); }
    /** Internal, not API. */
    public Msg postcard(Player sender, int map, org.bukkit.OfflinePlayer target, String to, String greeting) { return mail.postcard(sender, map, target, to, greeting); }
    /** Internal, not API. */
    public boolean playerPicker() { return mail.playerPicker(); }
    /** Internal, not API. */
    public void postcardFromChest(Player player, int map, Runnable back) { mail.postcardFromChest(player, map, back); }
    /** Internal, not API. */
    public void postcardByName(Player player, int map, String greeting, Runnable back) { mail.postcardByName(player, map, greeting, back); }
    /** Internal, not API. */
    public void greetingThenSend(Player player, int map, org.bukkit.OfflinePlayer target, String name, Runnable back) { mail.greetingThenSend(player, map, target, name, back); }
    /** Internal, not API. */
    public void captionFromChest(Player player, int map, Runnable back) { mail.captionFromChest(player, map, back); }
    /** Internal, not API. */
    public void collectPostcards(Player player, boolean manual) { mail.collectPostcards(player, manual); }
    /** Internal, not API. */
    public void postcardMode(Player player, String option, String name) { mail.postcardMode(player, option, name); }
    /** Internal, not API. */
    public int waitingPostcards(Player player) { return mail.waitingPostcards(player); }

    /** Internal, not API. */
    public ItemStack camera(Player forLanguage) { return cameras.camera(forLanguage); }
    /** Internal, not API. */
    public boolean preference(Player player, String key, boolean fallback) { return cameras.preference(player, key, fallback); }
    /** Internal, not API. */
    public void preference(Player player, String key, boolean value, boolean notify) { cameras.preference(player, key, value, notify); }
    /** Internal, not API. */
    public void cameraOption(Player player, String key) { cameras.cameraOption(player, key); }
    /** Internal, not API. */
    public List<Style> styles() { return cameras.styles(); }
    /** Internal, not API. */
    public String effectiveFormat(Player player, ItemStack camera) { return cameras.effectiveFormat(player, camera); }
    /** Internal, not API. */
    public Quality effectiveQuality(String format, Quality requested) { return cameras.effectiveQuality(format, requested); }
    /** Internal, not API. */
    public Component price(Player player, int units) { return cameras.price(player, units); }
    /** Internal, not API. */
    public List<String> formats() { return cameras.formats(); }
    /** Internal, not API. */
    public List<String> formats(Player player) { return cameras.formats(player); }
    /** Internal, not API. */
    public List<Style.Frame> frames() { return cameras.frames(); }
    /** Internal, not API. */
    public List<Integer> timers() { return cameras.timers(); }
    /** Internal, not API. */
    public int timerOf(ItemStack camera) { return cameras.timerOf(camera); }
    /** Internal, not API. */
    public Style styleOf(ItemStack camera) { return cameras.styleOf(camera); }
    /** Internal, not API. */
    public Style.Frame frameOf(ItemStack camera) { return cameras.frameOf(camera); }
    /** Internal, not API. */
    public List<Quality> qualities() { return cameras.qualities(); }
    /** Internal, not API. */
    public Quality qualityOf(ItemStack camera) { return cameras.qualityOf(camera); }
    /** Internal, not API. */
    public void openCameraMenu(Player player) { cameras.openCameraMenu(player); }
    /** Internal, not API. */
    public void openCameraChest(Player player) { cameras.openCameraChest(player); }
    /** Internal, not API. */
    public void cameraSetting(Player player, String setting) { cameras.cameraSetting(player, setting); }
    /** Internal, not API. */
    public void cameraSetting(Player player, ItemStack camera, String setting, boolean reopen) { cameras.cameraSetting(player, camera, setting, reopen); }
    /** Internal, not API. */
    public boolean isCamera(ItemStack item) { return cameras.isCamera(item); }
    /** Internal, not API. */
    public String formatOf(ItemStack camera) { return cameras.formatOf(camera); }
    /** Internal, not API. */
    public void setFormat(Player player, String[] args) { cameras.setFormat(player, args); }

    /** Internal, not API. */
    public void handleSharedEvents(EventStages stages) { listener.handleSharedEvents(stages); }
    public void onUse(PlayerInteractEvent event) { listener.onUse(event); }

    /** Internal, not API. */
    public void shoot(Player player) { shutter.shoot(player); }

    /** Internal, not API. */
    public void openAlbum(Player player, int page) { albums.openAlbum(player, page); }
    /** Internal, not API. */
    public void openAlbum(Player player, int page, String world) { albums.openAlbum(player, page, world); }
    /** Internal, not API. */
    public void openAlbum(Player player, int page, String world, String query) { albums.openAlbum(player, page, world, query); }
    /** Internal, not API. */
    public List<Album.Entry> ownShots(Player player) { return albums.ownShots(player); }
    /** Internal, not API. */
    public void preview(Player player, int map, java.util.function.Predicate<Player> access, Runnable back) { albums.preview(player, map, access, back); }
    /** Internal, not API. */
    public void tiles(Player player, int map, int page, Runnable back) { albums.tiles(player, map, page, back); }
    /** Internal, not API. */
    public void openAlbumChest(Player player, int page, String world, String query) { albums.openAlbumChest(player, page, world, query); }
    /** Internal, not API. */
    public void openHub(Player player) { albums.openHub(player); }
    /** Internal, not API. */
    public void community(Player player) { albums.community(player); }
    /** Internal, not API. */
    public void pickAlbumWorld(Player player, String query, Runnable back) { albums.pickAlbumWorld(player, query, back); }
    /** Internal, not API. */
    public void searchAlbum(Player player, String world, String query, Runnable back) { albums.searchAlbum(player, world, query, back); }
    /** Internal, not API. */
    public List<String> albumWorlds(Player player) { return albums.albumWorlds(player); }
    /** Internal, not API. */
    public boolean galleryOn(Player player) { return albums.galleryOn(player); }
    /** Internal, not API. */
    public boolean galleryPrints() { return albums.galleryPrints(); }
    /** Internal, not API. */
    public Album.Entry albumEntry(int map) { return albums.albumEntry(map); }
    /** Internal, not API. */
    public List<Integer> photoSet(int map) { return albums.photoSet(map); }
    /** Internal, not API. */
    public void openGallery(Player player, int page, boolean top, UUID onlyBy, String onlyName) { albums.openGallery(player, page, top, onlyBy, onlyName); }
    /** Internal, not API. */
    public void openGalleryChest(Player player, int page, boolean top, UUID onlyBy, String onlyName) { albums.openGalleryChest(player, page, top, onlyBy, onlyName); }
    /** Internal, not API. */
    public void gallery(Player player, String name) { albums.gallery(player, name); }

    /** Internal, not API. */
    public void publish(Player player, int map) { communityGallery.publish(player, map); }
    /** Internal, not API. */
    public void chestPublish(Player player, int map, Runnable back) { communityGallery.chestPublish(player, map, back); }
    /** Internal, not API. */
    public void confirmUnpublish(Player player, int map, Runnable back) { communityGallery.confirmUnpublish(player, map, back); }
    /** Internal, not API. */
    public void unpublish(Player player, int map) { communityGallery.unpublish(player, map); }
    /** Internal, not API. */
    public void like(Player player, int map) { communityGallery.like(player, map); }
    /** Internal, not API. */
    public void galleryPrint(Player player, int map) { communityGallery.galleryPrint(player, map); }

    /** Internal, not API. */
    public boolean contestEnabled() { return on(Feature.CONTEST) && host.getConfig().getBoolean(Feature.CONTEST.path, true); }
    /** Internal, not API. */
    public boolean activeContest() { return contests.activeContest(); }
    /** Internal, not API. */
    public String contestTitle(CommandSender sender) { return contests.contestTitle(sender); }
    /** Internal, not API. */
    public void openContest(Player player) { contests.openContest(player); }
    /** Internal, not API. */
    public void openContestChest(Player player) { contests.openContestChest(player); }
    /** Internal, not API. */
    public void openContestChest(Player player, int page) { contests.openContestChest(player, page); }
    /** Internal, not API. */
    public void openContestPicker(Player player) { contests.openContestPicker(player); }
    /** Internal, not API. */
    public void openContestPickerChest(Player player, int page) { contests.openContestPickerChest(player, page); }
    /** Internal, not API. */
    public void contestEnter(Player player, int map) { contests.contestEnter(player, map); }
    /** Internal, not API. */
    public String contestEnter(Player player, int map, boolean reopen) { return contests.contestEnter(player, map, reopen); }
    /** Internal, not API. */
    public String contestVote(Player player, int map) { return contests.contestVote(player, map); }
    /** Internal, not API. */
    public void contestAdmin(CommandSender sender, String action, String hours, String theme) { contests.contestAdmin(sender, action, hours, theme); }

    /** Internal, not API. */
    public void reprint(Player player, int mapId, boolean whole) { lab.reprint(player, mapId, whole); }
}
