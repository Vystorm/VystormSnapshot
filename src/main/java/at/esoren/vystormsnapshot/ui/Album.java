package at.esoren.vystormsnapshot.ui;


import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Who took which photo (photos/album.yml) and the album menu to look at and reprint your own photos. Server thread only. Internal, not API. */
public final class Album {
    /** Describes an album photo and its tile coordinates. Server thread only. Internal, not API. */
    public record Entry(int map, UUID photographer, String name, String world, String where, String date, String part, String caption, int width, boolean sharedLocation) {
        Entry(int map, UUID photographer, String name, String world, String where, String date, String part, String caption) {
            this(map, photographer, name, world, where, date, part, caption, 0, false);
        }
        /** Internal, not API. */
        public Entry(int map, UUID photographer, String name, String world, String where, String date, String part) {
            this(map, photographer, name, world, where, date, part, "");
        }
        Entry caption(String text) { return new Entry(map, photographer, name, world, where, date, part, text, width, sharedLocation); }
        Entry location(boolean shared) { return new Entry(map, photographer, name, world, where, date, part, caption, width, shared); }

        /** Internal, not API. */
        public String tileLabel() {
            if (width <= 0 || part.isEmpty()) return part;
            int[] tile = tileNumbers();
            if (tile == null) return part;
            int index = tile[0] - 1;
            return part + " · " + width + "×" + (tile[1] / width) + " · ↔ " + (index % width + 1) + " ↕ " + (index / width + 1);
        }

        /** Internal, not API. */
        public int[] tileNumbers() {
            String[] parts = part.split("/", -1);
            if (parts.length != 2) return null;
            try {
                int i = Integer.parseInt(parts[0]), n = Integer.parseInt(parts[1]);
                return i >= 1 && i <= n && n <= 64 ? new int[]{i, n} : null;
            } catch (NumberFormatException invalid) { return null; }
        }
    }

    /** Reports the result of a caption update. Server thread only. Internal, not API. */
    public enum Caption { SAVED, MISSING, NOT_OWNER, INVALID, UNAVAILABLE }

    private final Path file;
    private final Logger logger;
    private final AtomicFilesInterface files;
    private final PlatformCompatInterface platform;
    private final AlbumChest chest;
    private final Map<Integer, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Object> unreadable = new LinkedHashMap<>();
    /** Name the unreadable album.yml was moved to; while set the album is never saved. */
    private String broken;

    /** @param files {@code api.data().files()}; @param platform {@code api.compat().platform()} Internal, not API. */
    public Album(Path file, Logger logger, AtomicFilesInterface files, PlatformCompatInterface platform) {
        this.file = file;
        this.logger = logger;
        this.files = files;
        this.platform = platform;
        this.chest = new AlbumChest(this, platform);
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        YamlConfiguration yaml = new YamlConfiguration();
        try { yaml.load(file.toFile()); }
        catch (IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
            // Never start empty and overwrite the album with the next photo: move the file aside and stop saving.
            String aside = file.getFileName() + ".broken-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            try { Files.move(file, file.resolveSibling(aside)); broken = aside; }
            catch (IOException moveFailed) { broken = file.getFileName().toString(); }
            logger.severe("album.yml could not be read (" + failure.getMessage() + "). It was kept as photos/" + broken
                    + "; new photos are not added to the album until the next restart. Fix that file, rename it back to album.yml and restart.");
            return;
        }
        readRows(yaml);
    }

    /**
     * Reads album.yml or gallery.yml for {@code /snapshot reload album|gallery} and checks every row; throws instead of
     * returning a half-read file. A YAML error comes from Core's strict load ({@code "line L, column C: problem"}).
     * Internal, not API.
     */
    public static YamlConfiguration repaired(Vystorm.vystorm_core.config.YamlFilesInterface strict, Path file, String root) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        if (!java.nio.file.Files.isRegularFile(file)) throw new java.io.FileNotFoundException(file + " (No such file or directory)");
        var yaml = strict.loadStrict(file.toFile());
        var rows = yaml.getConfigurationSection(root);
        if (rows == null && (yaml.contains(root) || (!yaml.getKeys(false).isEmpty() && !yaml.contains("holds"))))
            throw new IOException("Expected a " + root + " section");
        if (rows != null) for (String id : rows.getKeys(false)) {
            if (Integer.parseInt(id) < 0 || !rows.isConfigurationSection(id)) throw new IOException("Invalid map " + id);
            java.util.UUID.fromString(rows.getString(id + ".by", ""));
            for (String field : java.util.List.of("likes", "notified")) {
                if (rows.contains(id + "." + field) && !rows.isList(id + "." + field)) throw new IOException("Invalid " + field + " for " + id);
                for (String voter : rows.getStringList(id + "." + field)) java.util.UUID.fromString(voter);
            }
        }
        if (yaml.contains("holds")) {
            var holds = yaml.getConfigurationSection("holds");
            if (!root.equals("exhibits") || holds == null) throw new IOException("Invalid moderation holds");
            for (String id : holds.getKeys(false))
                if (Integer.parseInt(id) < 0 || !holds.isString(id)) throw new IOException("Invalid hold " + id);
        }
        return yaml;
    }

    /** Internal, not API. @param yaml Core's YAML part, {@code api.data().yaml()} */
    public synchronized void reloadRepaired(Vystorm.vystorm_core.config.YamlFilesInterface yaml) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        var verified = repaired(yaml, file, "photos");
        entries.clear();
        unreadable.clear();
        broken = null;
        readRows(verified);
    }

    private void readRows(YamlConfiguration yaml) {
        ConfigurationSection photos = yaml.getConfigurationSection("photos");
        if (photos == null && yaml.contains("photos")) {
            broken = file.getFileName().toString();
            logger.severe("album.yml: photos must be a section; the file is unchanged and saving is disabled until restart.");
            return;
        }
        if (photos == null) return;
        for (String key : photos.getKeys(false)) {
            ConfigurationSection c = photos.getConfigurationSection(key);
            try {
                int map = Integer.parseInt(key);
                entries.put(map, new Entry(map, UUID.fromString(c.getString("by")), c.getString("name", "?"), c.getString("world", ""),
                        c.getString("where", ""), c.getString("date", ""), c.getString("part", ""), c.getString("caption", ""), c.getInt("width"), c.getBoolean("shared-location")));
            } catch (RuntimeException invalid) {
                Object raw = photos.get(key);
                unreadable.put(key, raw instanceof ConfigurationSection section ? snapshot(section) : raw);
                logger.warning("album.yml: invalid photo '" + key + "' is unavailable; its original data is preserved.");
            }
        }
    }

    private static Map<String, Object> snapshot(ConfigurationSection section) {
        Map<String, Object> values = new LinkedHashMap<>();
        section.getValues(false).forEach((key, value) -> values.put(key,
                value instanceof ConfigurationSection nested ? snapshot(nested) : value));
        return values;
    }

    /** Internal, not API. */
    public synchronized void add(Entry entry) {
        addAll(List.of(entry));
    }

    /** Adds the maps of one photo and writes album.yml once (1.23.0: a 64-map photo wrote it 64 times in one tick). Internal, not API. */
    public synchronized boolean addAll(List<Entry> added) {
        boolean changed = false;
        for (Entry entry : added) {
            if (unreadable.containsKey(Integer.toString(entry.map()))) {
                logger.warning("album.yml: refusing to replace invalid photo " + entry.map() + "; repair its data first.");
                continue;
            }
            entries.put(entry.map(), entry);
            changed = true;
        }
        return changed && save();
    }

    private boolean save() {
        if (broken != null) return false;
        YamlConfiguration yaml = new YamlConfiguration();
        unreadable.forEach((key, value) -> yaml.set("photos." + key, value));
        for (Entry e : entries.values()) {
            String base = "photos." + e.map();
            yaml.set(base + ".by", e.photographer().toString());
            yaml.set(base + ".name", e.name());
            yaml.set(base + ".world", e.world());
            yaml.set(base + ".where", e.where());
            yaml.set(base + ".date", e.date());
            if (e.width() > 0) yaml.set(base + ".width", e.width());
            if (e.sharedLocation()) yaml.set(base + ".shared-location", true);
            if (!e.part().isEmpty()) yaml.set(base + ".part", e.part());
            if (!e.caption().isEmpty()) yaml.set(base + ".caption", e.caption());
        }
        try { files.write(file, yaml); }
        catch (IOException failure) { logger.warning("Could not save album.yml: " + failure.getMessage()); return false; }
        return true;
    }

    /** Update the whole picture in one atomic write; a failed save leaves the old captions intact. Internal, not API. */
    public synchronized Caption caption(int map, UUID player, String text, int maxLength) {
        if (broken != null) return Caption.UNAVAILABLE;
        Entry entry = entries.get(map);
        if (entry == null) return Caption.MISSING;
        if (!entry.photographer().equals(player)) return Caption.NOT_OWNER;
        String value = text == null ? "" : text.strip();
        if (value.codePointCount(0, value.length()) > maxLength
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0x00a7
                        || c == 0x2028 || c == 0x2029)) return Caption.INVALID;
        Map<Integer, Entry> before = new LinkedHashMap<>();
        for (int id : set(map)) {
            Entry old = entries.get(id);
            before.put(id, old);
            entries.put(id, old.caption(value));
        }
        if (save()) return Caption.SAVED;
        entries.putAll(before);
        return Caption.UNAVAILABLE;
    }

    /** Internal, not API. */
    public boolean showLocation = true;

    /** Internal, not API. */
    public synchronized Entry entry(int map) {
        Entry photo = entries.get(map);
        return showLocation || photo == null ? photo : new Entry(photo.map(), photo.photographer(), photo.name(), photo.world(),
                "", photo.date(), photo.part(), photo.caption(), photo.width(), false);
    }

    /** Internal, not API. */
    public synchronized boolean shareLocation(UUID owner, int map, boolean share) {
        Entry photo = entries.get(map);
        if (photo == null || !photo.photographer().equals(owner) || broken != null) return false;
        Map<Integer, Entry> before = new LinkedHashMap<>();
        for (int id : set(map)) {
            Entry old = entries.get(id);
            before.put(id, old);
            entries.put(id, old.location(share));
        }
        if (save()) return true;
        entries.putAll(before);
        return false;
    }

    /** Internal, not API. */
    public synchronized List<Entry> shots(UUID owner, String world, String query) {
        Map<Integer, Entry> shots = new LinkedHashMap<>();
        for (Entry photo : of(owner, world, query)) {
            int first = set(photo.map()).getFirst();
            shots.putIfAbsent(first, entry(first));
        }
        return List.copyOf(shots.values());
    }

    /** Every photo, oldest first, as a read-only view (server thread; the rankings count it). Internal, not API. */
    public synchronized java.util.Collection<Entry> all() { return List.copyOf(entries.values()); }

    /** The file name the unreadable album.yml was moved to, or null when the album loaded fine. Internal, not API. */
    public synchronized String broken() { return broken; }

    /** All maps of the big photo this map belongs to, see {@link #set(Entry, java.util.function.IntFunction)}. Internal, not API. */
    public synchronized List<Integer> set(int map) {
        Entry entry = entries.get(map);
        return entry == null ? List.of(map) : set(entry, entries::get);
    }

    /** The newest photos of a player first. Internal, not API. */
    public synchronized List<Entry> of(UUID player) { return of(player, null); }

    synchronized List<Entry> of(UUID player, String world) {
        return of(player, world, null);
    }

    /** Internal, not API. */
    public synchronized List<Entry> of(UUID player, String world, String query) {
        String needle = query == null ? "" : query.strip().toLowerCase(java.util.Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry entry : entries.values()) if (entry.photographer().equals(player)
                && (world == null || entry.world().equalsIgnoreCase(world))
                && (needle.isEmpty() || entry.caption().toLowerCase(java.util.Locale.ROOT).contains(needle))) out.add(entry);
        java.util.Collections.reverse(out);
        return out;
    }

    /** Stored worlds, including unloaded ones; only suggest the player's own photo locations. */
    synchronized List<String> worlds(UUID player) {
        return of(player).stream().map(Entry::world).filter(world -> !world.isBlank()).distinct().sorted().toList();
    }

    /** A stored entry as it is, location included, without locking (the chest menus run on the server thread). */
    Entry stored(int map) { return entries.get(map); }

    /** The chest menus of this album. Internal, not API. */
    AlbumChest chest() { return chest; }

    /**
     * All maps of the big photo {@code clicked} belongs to ("2/6" → the six maps in order), or just {@code clicked}
     * when it is a single photo or a part of the set is missing.
     */
    static List<Integer> set(Entry clicked, java.util.function.IntFunction<Entry> lookup) {
        String[] part = clicked.part().split("/");
        if (part.length != 2) return List.of(clicked.map());
        try {
            int index = Integer.parseInt(part[0]), total = Integer.parseInt(part[1]);
            if (index < 1 || index > total || total > 64) return List.of(clicked.map());
            List<Integer> maps = new ArrayList<>();
            for (int i = 1; i <= total; i++) {
                Entry other = lookup.apply(clicked.map() - index + i);
                if (other == null || !other.photographer().equals(clicked.photographer()) || !other.part().equals(i + "/" + total))
                    return List.of(clicked.map());
                maps.add(other.map());
            }
            return maps;
        } catch (NumberFormatException wrong) {
            return List.of(clicked.map());
        }
    }

}
