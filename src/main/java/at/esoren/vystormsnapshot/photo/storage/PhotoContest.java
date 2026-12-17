package at.esoren.vystormsnapshot.photo.storage;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Photo contest ({@code photos/contest.yml}): an admin starts a contest with a theme and an end time; every player
 * enters one photo from the gallery and everyone votes once per photo (not for their own). The photo with the most
 * votes wins; on a tie the earlier entry wins. The last result is kept until the next contest starts. Server thread.
 * Server thread only. Internal, not API.
 */
public final class PhotoContest {
    /** Tracks one contestant’s photo and votes. Server thread only. Internal, not API. */
    public static final class Entry {
        /** Internal, not API. */
        public final int map;
        /** Internal, not API. */
        public final UUID photographer;
        /** Internal, not API. */
        public final String name;
        final long entered;
        /** Internal, not API. */
        public final Set<UUID> votes = new LinkedHashSet<>();
        Entry(int map, UUID photographer, String name, long entered) { this.map = map; this.photographer = photographer; this.name = name; this.entered = entered; }
    }
    /** Winner of a finished contest (map -1 = nobody entered). Server thread only. Internal, not API. */
    public record Result(String theme, int map, UUID photographer, String name, int votes) {}

    private final Path file;
    private final AtomicFilesInterface files;
    private String theme;
    private long ends;
    private long round;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private Result last;
    private final Map<UUID, Integer> prizes = new HashMap<>();

    /** Internal, not API. */
    public PhotoContest(Path file, AtomicFilesInterface files) {
        this.file = file;
        this.files = files;
        load();
    }

    /** Internal, not API. */
    public synchronized boolean running(long now) { return theme != null && now < ends; }
    /** Started and its end time has passed, but not yet closed. Internal, not API. */
    public synchronized boolean due(long now) { return theme != null && now >= ends; }
    /** Internal, not API. */
    public synchronized String theme() { return theme; }
    /** Internal, not API. */
    public synchronized long ends() { return ends; }
    /** Internal, not API. */
    public synchronized long round() { return round; }
    /** Internal, not API. */
    public synchronized Optional<Result> last() { return Optional.ofNullable(last); }
    /** Internal, not API. */
    public synchronized Collection<Entry> entries() { return List.copyOf(entries.values()); }

    /** Entries by votes (most first), then by entry time. Internal, not API. */
    public synchronized List<Entry> ranking() {
        List<Entry> list = new ArrayList<>(entries.values());
        list.sort(Comparator.comparingInt((Entry e) -> e.votes.size()).reversed().thenComparingLong(e -> e.entered));
        return list;
    }

    /** False when a contest is already running. Internal, not API. */
    public synchronized boolean start(String newTheme, long now, long durationMillis) {
        if (theme != null) return false;
        round++;
        theme = newTheme;
        ends = now + durationMillis;
        var old = new LinkedHashMap<>(entries);
        entries.clear();
        if (save()) return true;
        entries.putAll(old);
        theme = null;
        ends = 0;
        round--;
        return false;
    }

    /** {@code ok}, {@code closed}, {@code taken} (photo entered by someone else). Re-entering replaces the own entry. Internal, not API. */
    public synchronized String enter(int map, UUID photographer, String name, long now) {
        if (!running(now)) return "closed";
        for (Entry e : entries.values()) if (e.map == map && !e.photographer.equals(photographer)) return "taken";
        Entry old = entries.get(photographer);
        if (old != null && old.map == map) return "ok";
        entries.put(photographer, new Entry(map, photographer, name, now));
        if (save()) return "ok";
        if (old == null) entries.remove(photographer);
        else entries.put(photographer, old);
        return "unavailable";
    }

    /** {@code voted}, {@code unvoted}, {@code own}, {@code missing}, {@code closed}. Internal, not API. */
    public synchronized String vote(int map, UUID voter, long now) {
        if (!running(now)) return "closed";
        for (Entry e : entries.values()) {
            if (e.map != map) continue;
            if (e.photographer.equals(voter)) return "own";
            boolean removed = e.votes.remove(voter);
            if (!removed) e.votes.add(voter);
            if (save()) return removed ? "unvoted" : "voted";
            if (removed) e.votes.add(voter);
            else e.votes.remove(voter);
            return "unavailable";
        }
        return "missing";
    }

    /** Closes the contest (also before its end, by an admin); returns the result. Internal, not API. */
    public synchronized boolean withdraw(int map) {
        Entry entry = entries.values().stream().filter(e -> e.map == map).findFirst().orElse(null);
        if (entry == null) return true;
        entries.remove(entry.photographer);
        if (save()) return true;
        entries.put(entry.photographer, entry);
        return false;
    }

    /** Internal, not API. */
    public synchronized int claimXp(UUID player) {
        Integer amount = prizes.remove(player);
        if (amount == null) return 0;
        if (save()) return amount;
        prizes.put(player, amount);
        return 0;
    }

    /** Internal, not API. */
    public synchronized Result close() { return close(0); }

    /** Internal, not API. */
    public synchronized Result close(int xp) {
        if (theme == null) return null;
        List<Entry> ranking = ranking();
        Entry winner = ranking.isEmpty() ? null : ranking.getFirst();
        Result previous = last;
        long deadline = ends;
        var before = new LinkedHashMap<>(entries);
        last = winner == null ? new Result(theme, -1, null, "", 0) : new Result(theme, winner.map, winner.photographer, winner.name, winner.votes.size());
        theme = null;
        ends = 0;
        entries.clear();
        if (winner != null && xp > 0) prizes.merge(winner.photographer, xp, Integer::sum);
        if (save()) return last;
        if (winner != null && xp > 0) prizes.compute(winner.photographer, (k, n) -> n == xp ? null : n - xp);
        theme = last.theme();
        ends = deadline;
        last = previous;
        entries.putAll(before);
        return null;
    }

    private void load() {
        if (file == null || !Files.exists(file)) return;
        // a corrupt contest.yml is set aside by Core instead of being overwritten by the next save
        YamlConfiguration yaml = files.readYaml(file, java.util.logging.Logger.getLogger("VystormSnapshot"));
        if (yaml == null) return;
        var awards = yaml.getConfigurationSection("xp");
        if (awards != null) for (String id : awards.getKeys(false)) {
            try { prizes.put(UUID.fromString(id), awards.getInt(id)); }
            catch (IllegalArgumentException ignored) { /* damaged UUID */ }
        }
        theme = yaml.getString("theme");
        ends = yaml.getLong("ends");
        ConfigurationSection list = yaml.getConfigurationSection("entries");
        if (list != null) for (String key : list.getKeys(false)) {
            ConfigurationSection s = list.getConfigurationSection(key);
            try {
                UUID photographer = UUID.fromString(key);
                Entry e = new Entry(s.getInt("map"), photographer, s.getString("name", "?"), s.getLong("entered"));
                for (String v : s.getStringList("votes")) e.votes.add(UUID.fromString(v));
                entries.put(photographer, e);
            } catch (RuntimeException skipped) { /* broken entry */ }
        }
        if (yaml.isConfigurationSection("last")) {
            ConfigurationSection s = yaml.getConfigurationSection("last");
            String who = s.getString("photographer");
            try { last = new Result(s.getString("theme", ""), s.getInt("map", -1), who == null ? null : UUID.fromString(who), s.getString("name", ""), s.getInt("votes")); }
            catch (RuntimeException skipped) { last = null; }
        }
    }

    private boolean save() {
        if (file == null) return true;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("Photo contest (/snapshot contest). Written by VystormSnapshot."));
        if (theme != null) { yaml.set("theme", theme); yaml.set("ends", ends); }
        for (Entry e : entries.values()) {
            String k = "entries." + e.photographer;
            yaml.set(k + ".map", e.map);
            yaml.set(k + ".name", e.name);
            yaml.set(k + ".entered", e.entered);
            yaml.set(k + ".votes", e.votes.stream().map(UUID::toString).toList());
        }
        if (last != null) {
            yaml.set("last.theme", last.theme());
            yaml.set("last.map", last.map());
            if (last.photographer() != null) yaml.set("last.photographer", last.photographer().toString());
            yaml.set("last.name", last.name());
            yaml.set("last.votes", last.votes());
        }
        prizes.forEach((id, amount) -> yaml.set("xp." + id, amount));
        try { files.write(file, yaml); return true; }
        catch (IOException | RuntimeException failure) { java.util.logging.Logger.getLogger("VystormSnapshot").warning("contest.yml not saved: " + failure); return false; }
    }
}
