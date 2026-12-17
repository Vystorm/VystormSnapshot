package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.camera.internal.Format;
import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.camera.internal.Style;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.CameraMenu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.persistence.PersistentDataType;

/** Reads and updates camera items and player preferences. Server thread only. Internal, not API. */
public final class CameraService {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public CameraService(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Internal, not API. */
    public ItemStack camera(Player forLanguage) {
        ItemStack item = new ItemStack(plugin.settings.cameraMaterial);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(plugin.cameraKey(), PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        describe(item, forLanguage);
        return item;
    }

    /** Camera lore: how to shoot, the current film style, format and frame, and how to open the camera menu. */
    void describe(ItemStack camera, Player viewer) {
        List<Component> lore = new ArrayList<>();
        String format = effectiveFormat(viewer, camera);
        int[] dimensions = Format.parse(format);
        lore.add(plugin.language().component(viewer, plugin.settings.leftClick ? "camera-lore-left" : "camera-lore-right")
                .append(Component.text(" · ")).append(price(viewer, dimensions[0] * dimensions[1])));
        lore.add(plugin.language().component(viewer, "camera-lore-settings", "style", plugin.language().plain(viewer, "style-" + styleOf(camera).id),
                "format", format, "frame", plugin.language().plain(viewer, "frame-" + frameOf(camera).id)));
        if (plugin.settings.qualities.size() > 1) lore.add(plugin.language().component(viewer, "camera-lore-quality", "quality", plugin.language().plain(viewer, "quality-" + effectiveQuality(format, qualityOf(camera)).id)));
        int timer = timerOf(camera);
        if (plugin.settings.selfie && plugin.on(Feature.CAMERA_MENU)) lore.add(Component.text("/snapshot camera selfie-mode"));
        if (timer > 0) lore.add(plugin.language().component(viewer, "camera-lore-timer", "seconds", Integer.toString(timer)));
        if (plugin.on(Feature.CAMERA_MENU)) lore.add(plugin.language().component(viewer, "camera-lore-sneak-menu"));
        if (plugin.settings.menuKey && preference(viewer, "swap-menu", true)) lore.add(plugin.language().component(viewer, "camera-lore-menu"));
        plugin.core().compat().platform().editMeta(camera, meta -> {
            plugin.core().compat().platform().displayName(meta, plugin.language().component(viewer, "camera-name").decoration(TextDecoration.ITALIC, false));
            plugin.core().compat().platform().lore(meta, lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        });
    }

    /** Internal, not API. */
    public boolean preference(Player player, String key, boolean fallback) {
        if (player == null || player.getPersistentDataContainer() == null) return fallback;
        Byte setting = player.getPersistentDataContainer().get(new NamespacedKey(plugin.host, key), PersistentDataType.BYTE);
        return setting == null ? fallback : setting != 0;
    }

    /** Internal, not API. */
    public void preference(Player player, String key, boolean value, boolean notify) {
        player.getPersistentDataContainer().set(new NamespacedKey(plugin.host, key), PersistentDataType.BYTE, (byte) (value ? 1 : 0));
        if (notify) player.sendMessage(key + " " + (value ? "✓" : "✗"));
    }

    /** Internal, not API. */
    public void cameraOption(Player player, String key) {
        if (key == null) { openCameraMenu(player); return; }
        if (key.equals("pickup")) { plugin.lab.collectPrints(player); return; }
        if (key.equals("location")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!(held.getItemMeta() instanceof org.bukkit.inventory.meta.MapMeta meta) || meta.getMapView() == null) { plugin.language().send(player, "postcard.no-photo"); return; }
            int map = meta.getMapView().getId();
            Album.Entry photo = plugin.album().entry(map);
            if (photo == null || !photo.photographer().equals(player.getUniqueId()) || photo.where().isEmpty()) { plugin.language().send(player, "denied"); return; }
            plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("panel.location"), photo.where() + " · " + (photo.sharedLocation() ? "✗" : "✓"),
                    () -> { if (!plugin.album().shareLocation(player.getUniqueId(), map, !photo.sharedLocation())) plugin.language().send(player, "storage-error"); },
                    () -> {}, who -> plugin.settings.showLocation);
            return;
        }
        if (!List.of("swap-menu", "sneak-selfie", "selfie-mode", "like-alerts", "contest-news").contains(key)) { plugin.language().send(player, "hold-camera"); return; }
        boolean fallback = !key.equals("selfie-mode") && !key.equals("contest-news");
        preference(player, key, !preference(player, key, fallback), true);
        ItemStack held = player.getInventory().getItemInMainHand();
        if (isCamera(held)) describe(held, player);
    }

    /** Internal, not API. */
    public List<Style> styles() { return plugin.settings.styles; }

    /** Internal, not API. */
    public String effectiveFormat(Player player, ItemStack camera) {
        String requested = formatOf(camera);
        return plugin.settings.formats.contains(requested) && mayUse(player, requested) ? requested : "1x1";
    }

    /** Internal, not API. */
    public Quality effectiveQuality(String format, Quality requested) {
        int[] size = Format.parse(format);
        int maps = size == null ? 1 : size[0] * size[1];
        return Quality.fitting(requested, (long) maps * Optics.SIZE * Optics.SIZE, plugin.settings.maxSamples);
    }

    /** Internal, not API. */
    public Component price(Player player, int units) {
        if (plugin.settings.film == null || (player != null && player.getGameMode() == GameMode.CREATIVE)) return Component.text("0");
        return Component.text(units + " × ").append(Component.translatable(plugin.settings.film.getTranslationKey()));
    }

    void shortage(Player player, int units) {
        Component line = plugin.language().component(player, "no-film", "film", "◊")
                .replaceText(change -> change.matchLiteral("◊").replacement(price(player, units)));
        plugin.core().compat().platform().sendActionBar(player, line);
    }

    /** Internal, not API. */
    public List<String> formats() { return plugin.settings.formats; }

    /** The formats {@code player} may choose: big ones (more than big-photos.max-maps maps) need vystormsnapshot.format.large. Internal, not API. */
    public List<String> formats(Player player) {
        return plugin.settings.formats.stream().filter(format -> mayUse(player, format)).toList();
    }

    boolean mayUse(Player player, String format) {
        int[] size = Format.parse(format);
        return size != null && (size[0] * size[1] <= plugin.settings.maxMapsWithoutPermission || player == null || player.hasPermission("vystormsnapshot.format.large"));
    }

    /** Internal, not API. */
    public List<Style.Frame> frames() { return plugin.settings.frames; }

    /** Internal, not API. */
    public List<Integer> timers() { return plugin.settings.timers; }

    /** Self-timer seconds of a camera; 0 (no timer) when unset or switched off by the admin. Internal, not API. */
    public int timerOf(ItemStack camera) {
        Integer seconds = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(plugin.timerKey(), PersistentDataType.INTEGER);
        return seconds != null && plugin.settings.timers.contains(seconds) ? seconds : 0;
    }

    /** The film style of a camera; cameras without one (or with a style the admin switched off) use the first allowed. Internal, not API. */
    public Style styleOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(plugin.styleKey(), PersistentDataType.STRING);
        Style style = Style.parse(id == null ? "color" : id);
        return style != null && plugin.settings.styles.contains(style) ? style : plugin.settings.styles.contains(Style.COLOR) ? Style.COLOR : plugin.settings.styles.getFirst();
    }

    /** Internal, not API. */
    public Style.Frame frameOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(plugin.frameKey(), PersistentDataType.STRING);
        Style.Frame frame = Style.Frame.parse(id == null ? "none" : id);
        return frame != null && plugin.settings.frames.contains(frame) ? frame : plugin.settings.frames.contains(Style.Frame.NONE) ? Style.Frame.NONE : plugin.settings.frames.getFirst();
    }

    /** Internal, not API. */
    public List<Quality> qualities() { return plugin.settings.qualities; }

    /** Photo quality of a camera; cameras without one (or with a level the admin removed) use photo-quality.default. Internal, not API. */
    public Quality qualityOf(ItemStack camera) {
        String id = camera == null || !camera.hasItemMeta() ? null : camera.getItemMeta().getPersistentDataContainer().get(plugin.qualityKey(), PersistentDataType.STRING);
        Quality quality = Quality.parse(id);
        return quality != null && plugin.settings.qualities.contains(quality) ? quality : plugin.settings.defaultQuality;
    }

    /** Internal, not API. */
    public void openCameraMenu(Player player) {
        if (plugin.off(player, Feature.CAMERA_MENU)) return;
        if (plugin.openPanel(player, "camera", 0, null, null, null, null, false)) return;
        openCameraChest(player);
    }

    /** Internal, not API. */
    public void openCameraChest(Player player) {
        ItemStack camera = player.getInventory().getItemInMainHand();
        if (!isCamera(camera)) { plugin.language().send(player, "hold-camera"); return; }
        player.openInventory(CameraMenu.open(plugin.core().compat().platform(), plugin, plugin.language(), player, camera));
    }

    /** A click in the camera menu: change a setting of the camera in hand, or open the album or the gallery. Internal, not API. */
    public void cameraSetting(Player player, String setting) { cameraSetting(player, setting, true); }

    void cameraSetting(Player player, String setting, boolean reopen) {
        cameraSetting(player, player.getInventory().getItemInMainHand(), setting, reopen);
    }

    /**
     * {@code camera} is the item to change: the main hand for the chest menu, the slot a Core screen was opened with
     * for the screen (a Core screen hides the hand by selecting an empty slot while it is open).
     * Internal, not API.
     */
    public void cameraSetting(Player player, ItemStack camera, String setting, boolean reopen) {
        if (setting.equals("album")) { plugin.openAlbum(player, 0); return; }
        if (setting.equals("gallery")) { if (plugin.galleryOn(player)) plugin.openGallery(player, 0, preference(player, "gallery-top", false), null, null); return; }
        if (!isCamera(camera)) { player.closeInventory(); plugin.language().send(player, "hold-camera"); return; }
        String[] parts = setting.split(":", 2);
        if (parts[0].equals("timer")) {
            int seconds;
            try { seconds = Integer.parseInt(parts[1]); } catch (NumberFormatException wrong) { return; }
            if (!plugin.settings.timers.contains(seconds)) return;
            plugin.core().compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(plugin.timerKey(), PersistentDataType.INTEGER, seconds));
            describe(camera, player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
            if (reopen) openCameraMenu(player);
            return;
        }
        NamespacedKey key = switch (parts[0]) {
            case "style" -> Style.parse(parts[1]) != null && plugin.settings.styles.contains(Style.parse(parts[1])) ? plugin.styleKey() : null;
            case "frame" -> Style.Frame.parse(parts[1]) != null && plugin.settings.frames.contains(Style.Frame.parse(parts[1])) ? plugin.frameKey() : null;
            case "format" -> plugin.settings.formats.contains(parts[1]) && mayUse(player, parts[1]) ? plugin.formatKey() : null;
            case "quality" -> Quality.parse(parts[1]) != null && plugin.settings.qualities.contains(Quality.parse(parts[1])) ? plugin.qualityKey() : null;
            default -> null;
        };
        if (key == null) return;
        plugin.core().compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, parts[1]));
        describe(camera, player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
        if (reopen) openCameraMenu(player);
    }

    /** Internal, not API. */
    public boolean isCamera(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(plugin.cameraKey(), PersistentDataType.BYTE);
    }

    /** Internal, not API. */
    public String formatOf(ItemStack camera) {
        if (camera == null || !camera.hasItemMeta()) return "1x1";
        return camera.getItemMeta().getPersistentDataContainer().getOrDefault(plugin.formatKey(), PersistentDataType.STRING, "1x1");
    }

    /** {@code /snapshot format <WxH>} on the camera in hand. Internal, not API. */
    public void setFormat(Player player, String[] args) {
        if (plugin.off(player, Feature.BIG_PHOTOS)) return;
        ItemStack camera = player.getInventory().getItemInMainHand();
        if (!isCamera(camera)) { plugin.language().send(player, "hold-camera"); return; }
        if (args.length < 2 || !formats(player).contains(args[1].toLowerCase(Locale.ROOT))) {
            plugin.language().send(player, "usage-format", "formats", String.join(", ", formats(player)));
            return;
        }
        String chosen = args[1].toLowerCase(Locale.ROOT);
        plugin.core().compat().platform().editMeta(camera, meta -> meta.getPersistentDataContainer().set(plugin.formatKey(), PersistentDataType.STRING, chosen));
        describe(camera, player);
        int[] size = Format.parse(chosen);
        plugin.language().send(player, "format-set", "format", chosen, "maps", Integer.toString(size[0] * size[1]));
    }
}
