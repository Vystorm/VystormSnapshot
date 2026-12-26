package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.render.BlockTextures;
import at.esoren.vystormsnapshot.render.GeneratedTextures;
import at.esoren.vystormsnapshot.render.MobModels;
import at.esoren.vystormsnapshot.render.SkinCache;
import at.esoren.vystormsnapshot.render.VanillaTextures;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Manages texture sources, skin caches and render diagnostics. Server thread only. Internal, not API. */
public final class TextureService {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public TextureService(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public void start() {
        assets = new SkinCache(plugin.core().compat().platform(), plugin.host.getLogger());
        vanilla = new VanillaTextures(plugin.host.getDataFolder().toPath().resolve("cache"), plugin.core().data().files(), plugin.host.getLogger());
    }

    /** Internal, not API. */
    public void requestOnlineSkins() {
        if (playerSkins) for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) assets.request(player);
    }

    /** Internal, not API. */
    public void close() {
        assetGeneration++;
        if (assets != null) assets.close();
        if (vanilla != null) vanilla.close();
    }

    /** Internal, not API. */
    public SkinCache skins() { return assets; }

    SkinCache assets;
    /** The opt-in download of the block textures from Mojang (rendering.vanilla-textures). */
    private VanillaTextures vanilla;
    volatile BlockTextures blockTextures = BlockTextures.EMPTY;
    private volatile long assetGeneration;
    boolean playerSkins = true;

    /** What {@code /snapshot status} says about the block textures. Server thread only. Internal, not API. */
    public enum TextureState { OFF, MISSING, LOADING, LOADED, FAILED }

    volatile TextureState textureState = TextureState.OFF;
    private volatile String textureProblem = "";
    private volatile java.nio.file.Path texturePack;
    /** Admins who already got the missing-textures hint since they joined. */
    final java.util.Set<UUID> textureHinted = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Snapshot's own textures (1.25.0); one instance so its cache survives a reload. */
    private final GeneratedTextures generatedTextures = new GeneratedTextures();

    /** The generated textures when rendering.generated-textures is on, else null. */
    private GeneratedTextures generatedOrNull() {
        return plugin.on(Feature.GENERATED_TEXTURES) ? generatedTextures : null;
    }

    /** True while photos use Snapshot's generated textures for blocks without a pack texture. */
    boolean generatedActive() {
        return blockTextures.generated();
    }

    void loadTextures() {
        playerSkins = plugin.on(Feature.SKINS);
        long generation = ++assetGeneration;
        textureHinted.clear();
        if (!plugin.on(Feature.TEXTURES)) { // block-textures.enabled off: map colours
            blockTextures = BlockTextures.EMPTY;
            textureState = TextureState.OFF;
            startVanilla(null);
            if (plugin.host.getLogger() != null) plugin.host.getLogger().info("Camera texture source: none (block-textures.enabled: false), photos use flat map colours.");
            return;
        }
        GeneratedTextures own = generatedOrNull();
        var pack = plugin.host.getDataFolder().toPath().resolve(plugin.host.getConfig().getString("rendering.resource-pack", "textures.zip"));
        texturePack = pack;
        boolean fetching = startVanilla(pack);
        if (!java.nio.file.Files.isRegularFile(pack)) {
            blockTextures = BlockTextures.EMPTY.withGenerated(own);
            textureState = TextureState.MISSING;
            if (own != null) plugin.host.getLogger().info("Camera texture source: Snapshot's own generated textures (no " + pack.getFileName()
                    + (fetching ? "; the download from Mojang is running and replaces them when it is done)." : "). For Minecraft's original"
                    + " textures use the Snapshot admin menu (/vadmin) or /snapshot textures mojang."));
            else if (fetching) plugin.host.getLogger().info("Camera texture pack missing: " + pack + ". Photos use flat map colours until the download from Mojang"
                    + " (rendering.vanilla-textures) has written it.");
            else plugin.host.getLogger().warning("Camera texture pack missing: " + pack + ". Photos use flat map colours until you put a textures.zip"
                    + " (assets/minecraft/textures/block, models/block, blockstates from a Minecraft client jar) there and run /snapshot reload,"
                    + " or set rendering.generated-textures to true for Snapshot's own textures, or set rendering.vanilla-textures.download"
                    + " and rendering.vanilla-textures.accept-download to true to let the plugin download them from Mojang.");
            return;
        }
        if (textureState != TextureState.LOADED) textureState = TextureState.LOADING;
        // until the pack is read, photos keep what they had, at least the generated textures
        if (blockTextures.size() == 0) blockTextures = BlockTextures.EMPTY.withGenerated(own);
        boolean mojang = java.nio.file.Files.isRegularFile(VanillaTextures.sidecar(pack));
        boolean mobs = plugin.on(Feature.MOB_MODELS);
        boolean queued = assets.background(() -> {
            try {
                BlockTextures loaded = BlockTextures.load(pack).withGenerated(own);
                // rendering.mob-models off: without mob textures every mob stays a coloured block
                if (!mobs) loaded = loaded.withoutEntities();
                // the model file is read here, not in the first photo's tick on the server thread
                else if (loaded.entityCount() > 0) MobModels.all();
                if (generation == assetGeneration) {
                    blockTextures = loaded.size() > 0 ? loaded : BlockTextures.EMPTY.withGenerated(own);
                    textureState = loaded.size() > 0 ? TextureState.LOADED : TextureState.FAILED;
                    textureProblem = loaded.size() > 0 ? "" : "no block textures inside (assets/minecraft/textures/block)";
                    if (loaded.size() > 0) plugin.host.getLogger().info("Camera textures loaded: " + loaded.size() + ". Camera texture source: " + pack.getFileName()
                            + (mojang ? " (downloaded from Mojang)" : " (your own file)") + (own != null ? ", Snapshot's generated textures for blocks it lacks." : ".")
                            + (loaded.entityCount() > 0 ? " Mob textures: " + loaded.entityCount() + "." : mobs ? " No mob textures in it: mobs are particle clouds." : ""));
                    else plugin.host.getLogger().warning("Camera texture pack " + pack + " has no block textures in assets/minecraft/textures/block; photos use "
                            + (own != null ? "Snapshot's generated textures." : "map colours."));
                }
            } catch (IOException | RuntimeException failure) {
                if (generation == assetGeneration) {
                    textureState = TextureState.FAILED;
                    textureProblem = String.valueOf(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
                }
                plugin.host.getLogger().log(Level.WARNING, "Could not load camera textures; previous textures remain active", failure);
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
        var config = plugin.host.getConfig();
        var settings = new VanillaTextures.Settings(pack != null && plugin.on(Feature.VANILLA_TEXTURES),
                config.getBoolean("rendering.vanilla-textures.accept-download", false),
                config.getString("rendering.vanilla-textures.version", VanillaTextures.AUTO),
                VanillaTextures.serverMinecraftVersion(), pack);
        return vanilla.start(settings, () -> {
            try {
                SnapshotThreads.later(plugin, () -> {
                    if (!plugin.host.isEnabled()) return;
                    // the admin chose "own" while the download was still running: keep its result aside
                    if (!plugin.on(Feature.VANILLA_TEXTURES)) putAside(pack);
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
            case OFF -> plugin.language().send(sender, "status.vanilla-off");
            case CONSENT -> plugin.language().send(sender, "status.vanilla-consent");
            case OWN_FILE -> plugin.language().send(sender, "status.vanilla-own-file", "path", path);
            case CHECKING -> plugin.language().send(sender, "status.vanilla-checking");
            case DOWNLOADING -> plugin.language().send(sender, "status.vanilla-downloading", "version", version, "percent", Integer.toString(state.percent()),
                    "size", VanillaTextures.mb(state.size()));
            case DONE -> plugin.language().send(sender, "status.vanilla-done", "version", version,
                    "date", state.date() == null ? "?" : state.date().substring(0, Math.min(10, state.date().length())));
            case FAILED -> {
                if (state.retryAt() > 0) plugin.language().send(sender, "status.vanilla-retrying", "problem", String.valueOf(state.problem()),
                        "time", SkinCache.duration(Math.max(0, state.retryAt() - System.currentTimeMillis())));
                else plugin.language().send(sender, "status.vanilla-failed", "problem", String.valueOf(state.problem()));
            }
        }
    }

    /** {@code /snapshot status}: block textures and player skins as the photos see them now. Internal, not API. */
    public void status(CommandSender sender) {
        plugin.language().send(sender, "status.title");
        String path = String.valueOf(texturePack == null ? plugin.host.getDataFolder().toPath().resolve("textures.zip") : texturePack);
        switch (textureState) {
            case OFF -> plugin.language().send(sender, "status.textures-off");
            case MISSING -> plugin.language().send(sender, blockTextures.generated() ? "status.textures-generated" : "status.textures-missing", "path", path);
            case LOADING -> plugin.language().send(sender, "status.textures-loading", "path", path);
            case LOADED -> {
                plugin.language().send(sender, "status.textures-loaded", "count", Integer.toString(blockTextures.size()), "path", path);
                if (blockTextures.generated()) plugin.language().send(sender, "status.textures-generated-rest");
            }
            case FAILED -> plugin.language().send(sender, "status.textures-failed", "path", path, "problem", textureProblem,
                    "count", Integer.toString(blockTextures.size()));
        }
        vanillaStatus(sender, path);
        renderStatus(sender);
        if (!playerSkins || assets == null) { plugin.language().send(sender, "status.skins-off"); return; }
        SkinCache.Status skins = assets.status();
        if (skins.lastFailure() == null) plugin.language().send(sender, "status.skins-on", "count", Integer.toString(skins.cached()));
        else plugin.language().send(sender, "status.skins-failure", "count", Integer.toString(skins.cached()), "waiting", Integer.toString(skins.waiting()),
                "problem", skins.lastFailure(), "ago", SkinCache.duration(System.currentTimeMillis() - skins.lastFailureAt()));
    }

    /** Photo quality settings and the server time the last photos cost (1.23.0). */
    private void renderStatus(CommandSender sender) {
        // fields may be unset in a plugin built by hand (tests) before load()
        Quality shown = plugin.settings.defaultQuality == null ? Quality.NORMAL : plugin.settings.defaultQuality;
        List<Quality> levels = plugin.settings.qualities == null ? List.of(shown) : plugin.settings.qualities;
        plugin.language().send(sender, "status.quality", "quality", plugin.language().plain(sender, "quality-" + shown.id),
                "levels", String.join(", ", levels.stream().map(q -> q.id).toList()), "budget", String.format(Locale.ROOT, "%.1f", plugin.settings.tickBudgetMs),
                "jobs", Integer.toString(plugin.lab.jobs == null ? 0 : plugin.lab.jobs.size()));
        if (plugin.lab.recentRenders != null) for (String[] r : plugin.lab.recentRenders) plugin.language().send(sender, "status.render", "format", r[0], "quality", r[1], "rays", r[2], "ms", r[3],
                "ticks", r[4], "seconds", r[5], "per-tick", r[6], "save", r[7]);
    }

    /** Once per session: an admin who takes a photo while the textures are missing is told where the file goes. Internal, not API. */
    public void textureHint(Player player) {
        if (textureState != TextureState.MISSING || blockTextures.generated() || !player.hasPermission("vystormsnapshot.admin") || !textureHinted.add(player.getUniqueId())) return;
        plugin.language().send(player, "status.textures-hint", "path", String.valueOf(texturePack));
    }

    /**
     * {@code /snapshot textures [mojang|own] [confirm]} and the two entries in the admin menu (1.25.0). "mojang" shows
     * the Minecraft EULA sentence and link, asks for confirmation (a dialog for players, "confirm" from the console),
     * then turns on rendering.vanilla-textures.download and accept-download and starts the existing download. "own"
     * turns the download off and puts the plugin's downloaded textures.zip aside in cache/ (never deleted), so Snapshot's
     * generated textures show again; switching back to Mojang reuses that file without a new download.
     * Internal, not API.
     */
    public void textures(CommandSender sender, String source, String confirmation) {
        if (source == null) { status(sender); plugin.language().send(sender, "textures.usage"); return; }
        switch (source.toLowerCase(Locale.ROOT)) {
            case "mojang" -> {
                if (sender instanceof Player player) {
                    plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("textures.menu-mojang"), plugin.language().plain(player, "textures.eula"),
                            () -> useMojang(player), () -> {}, who -> who.hasPermission("vystormsnapshot.admin"));
                } else if ("confirm".equalsIgnoreCase(confirmation)) {
                    useMojang(sender);
                } else {
                    plugin.language().send(sender, "textures.eula");
                    plugin.language().send(sender, "textures.console-confirm");
                }
            }
            case "own" -> useOwn(sender);
            default -> plugin.language().send(sender, "textures.usage");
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
            plugin.host.getLogger().log(Level.WARNING, "Could not put the downloaded Mojang textures aside", failure);
            return false;
        }
    }

    /** Where "own" puts the plugin's downloaded zip and its sidecar aside. */
    private java.nio.file.Path[] parked(java.nio.file.Path pack) {
        var cache = plugin.host.getDataFolder().toPath().resolve("cache");
        return new java.nio.file.Path[]{cache.resolve("mojang-" + pack.getFileName()), cache.resolve("mojang-" + VanillaTextures.sidecar(pack).getFileName())};
    }

    private java.nio.file.Path pack() {
        return plugin.host.getDataFolder().toPath().resolve(plugin.host.getConfig().getString("rendering.resource-pack", "textures.zip"));
    }

    /** Re-reads config.yml first: a file with a YAML error is never saved over. */
    private boolean setTextureKeys(CommandSender sender, boolean mojang) {
        String problem = SnapshotSettings.readConfig(plugin.core().data().yaml(), plugin.host);
        if (problem != null) { plugin.language().send(sender, "config-error", "problem", problem); return false; }
        var config = plugin.host.getConfig();
        config.set("rendering.vanilla-textures.download", mojang);
        config.set("rendering.vanilla-textures.accept-download", mojang);
        config.set(Feature.TEXTURES.path, true);
        if (!mojang) config.set(Feature.GENERATED_TEXTURES.path, true);
        plugin.host.saveConfig();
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
            plugin.host.getLogger().log(Level.WARNING, "Could not move the earlier Mojang textures back; they are downloaded again", failure);
        }
        if (!setTextureKeys(sender, true)) return;
        String problem = plugin.load();
        if (problem != null) { plugin.language().send(sender, "config-error", "problem", problem); return; }
        boolean foreign = java.nio.file.Files.isRegularFile(pack) && !java.nio.file.Files.isRegularFile(VanillaTextures.sidecar(pack));
        plugin.language().send(sender, foreign ? "textures.own-file-kept" : "textures.mojang-started", "path", String.valueOf(pack));
        vanillaStatus(sender, String.valueOf(pack));
    }

    private void useOwn(CommandSender sender) {
        var pack = pack();
        var side = VanillaTextures.sidecar(pack);
        boolean foreign = java.nio.file.Files.isRegularFile(pack) && !java.nio.file.Files.isRegularFile(side);
        if (!setTextureKeys(sender, false)) return;
        if (!foreign && !putAside(pack)) plugin.language().send(sender, "storage-error");
        String problem = plugin.load();
        if (problem != null) { plugin.language().send(sender, "config-error", "problem", problem); return; }
        plugin.language().send(sender, foreign ? "textures.own-file-in-use" : "textures.own-active", "path", String.valueOf(pack));
    }
}
