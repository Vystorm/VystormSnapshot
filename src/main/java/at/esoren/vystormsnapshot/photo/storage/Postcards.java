package at.esoren.vystormsnapshot.photo.storage;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Postcards: a player sends a copy of a photo with a short greeting to another player. Online recipients get the card
 * at once; for offline ones it waits in {@code postcards.yml} and arrives on the next join (with a Core inbox note).
 * The card is a copy of the photo map, so it costs no extra map. Pure storage, server thread.
 * Server thread only. Internal, not API.
 */
public final class Postcards {
    /** Internal, not API. */
    public static final int MAX_PENDING = 27, MAX_TEXT = 80;

    /** Stores a postcard awaiting delivery. Server thread only. Internal, not API. */
    public record Card(int map, UUID from, String fromName, String text, long sent) {}

    private final Path file;
    private final AtomicFilesInterface files;
    private final Map<UUID, List<Card>> pending = new HashMap<>();
    private final Set<UUID> inboxOnly = new HashSet<>();
    private final Map<UUID, Set<UUID>> blocked = new HashMap<>();
    private final Map<UUID, List<Long>> sent = new HashMap<>();

    /** Internal, not API. */
    public Postcards(Path file, AtomicFilesInterface files) {
        this.file = file;
        this.files = files;
        if (!Files.exists(file)) return;
        // a corrupt postcards.yml is set aside by Core instead of being overwritten by the next save
        YamlConfiguration yaml = files.readYaml(file, java.util.logging.Logger.getLogger("VystormSnapshot"));
        if (yaml == null) return;
        for (String id : yaml.getStringList("inbox-only")) {
            try { inboxOnly.add(UUID.fromString(id)); } catch (IllegalArgumentException ignored) {}
        }
        var filters = yaml.getConfigurationSection("blocked");
        if (filters != null) for (String id : filters.getKeys(false)) {
            try {
                Set<UUID> ids = new HashSet<>();
                for (String sender : filters.getStringList(id)) ids.add(UUID.fromString(sender));
                blocked.put(UUID.fromString(id), ids);
            } catch (IllegalArgumentException ignored) {}
        }
        ConfigurationSection history = yaml.getConfigurationSection("sent");
        if (history != null) for (String id : history.getKeys(false)) {
            try {
                var times = new ArrayList<>(history.getLongList(id));
                times.removeIf(time -> System.currentTimeMillis() - time >= 86_400_000L);
                if (!times.isEmpty()) sent.put(UUID.fromString(id), times);
            } catch (IllegalArgumentException ignored) { /* damaged sender id */ }
        }
        ConfigurationSection all = yaml.getConfigurationSection("pending");
        if (all != null) for (String key : all.getKeys(false)) try {
            List<Card> cards = new ArrayList<>();
            for (Map<?, ?> raw : all.getMapList(key)) {
                Object map = raw.get("map"), from = raw.get("from"), name = raw.get("name"), text = raw.get("text"), at = raw.get("sent");
                if (map instanceof Number m && from instanceof String f && name instanceof String n && text instanceof String t && at instanceof Number s)
                    cards.add(new Card(m.intValue(), UUID.fromString(f), n, t, s.longValue()));
            }
            if (!cards.isEmpty()) pending.put(UUID.fromString(key), cards);
        } catch (IllegalArgumentException ignored) { /* damaged row */ }
    }

    /** Clean greeting: no colour codes or line breaks, at most {@link #MAX_TEXT} characters; null if unusable. Internal, not API. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String text = raw.replaceAll("\\u00a7.?", "").replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ").replaceAll("\\s{2,}", " ").strip();
        return text.codePointCount(0, text.length()) > MAX_TEXT ? null : text;
    }

    /** Fewer than {@code perDay} cards in the last 24 hours. */
    static boolean allowed(List<Long> times, long now, int perDay) {
        return times.stream().filter(t -> now - t < 86_400_000L).count() < perDay;
    }

    /** Internal, not API. */
    public synchronized boolean mayBeSent(UUID sender, long now, int perDay) { return allowed(sent.getOrDefault(sender, List.of()), now, perDay); }

    /** Internal, not API. */
    public synchronized boolean inboxOnly(UUID owner) { return inboxOnly.contains(owner); }
    /** Internal, not API. */
    public synchronized boolean blocked(UUID owner, UUID sender) { return blocked.getOrDefault(owner, Set.of()).contains(sender); }

    /** Internal, not API. */
    public synchronized boolean deliveryMode(UUID owner, boolean inbox) {
        boolean before = inboxOnly(owner);
        if (inbox) inboxOnly.add(owner); else inboxOnly.remove(owner);
        if (save()) return true;
        if (before) inboxOnly.add(owner); else inboxOnly.remove(owner);
        return false;
    }

    /** Internal, not API. */
    public synchronized boolean block(UUID owner, UUID sender, boolean block) {
        var ids = blocked.computeIfAbsent(owner, k -> new HashSet<>());
        boolean before = ids.contains(sender);
        if (block) ids.add(sender); else ids.remove(sender);
        if (save()) return true;
        if (before) ids.add(sender); else ids.remove(sender);
        return false;
    }

    /** Internal, not API. */
    public synchronized long minutesUntilAllowed(UUID owner, long now, int limit) {
        var times = sent.getOrDefault(owner, List.of()).stream().filter(t -> now - t < 86_400_000L).sorted().toList();
        return times.size() < limit ? 0 : (times.get(times.size() - limit) + 86_400_000L - now + 59_999) / 60_000;
    }

    /** Internal, not API. */
    public synchronized int pending(UUID player) { return pending.getOrDefault(player, List.of()).size(); }

    /** Keeps a card for later; false when the recipient's mailbox is full or the file could not be written. Internal, not API. */
    public synchronized boolean keep(UUID to, Card card) {
        return keep(to, card, false);
    }

    /** Internal, not API. */
    public synchronized boolean keep(UUID to, Card card, boolean recordSend) {
        List<Card> cards = pending.computeIfAbsent(to, k -> new ArrayList<>());
        if (cards.size() >= MAX_PENDING) return false;
        cards.add(card);
        if (recordSend) sent.computeIfAbsent(card.from(), key -> new ArrayList<>()).add(card.sent());
        if (save()) return true;
        if (recordSend) sent.getOrDefault(card.from(), new ArrayList<>()).remove(Long.valueOf(card.sent()));
        cards.remove(card);
        if (cards.isEmpty()) pending.remove(to);
        return false;
    }

    /** Internal, not API. */
    public synchronized List<Card> waiting(UUID to) {
        return List.copyOf(pending.getOrDefault(to, List.of()));
    }

    /** Internal, not API. */
    public synchronized boolean acknowledge(UUID to, Card card) {
        List<Card> cards = pending.get(to);
        int index = cards == null ? -1 : cards.indexOf(card);
        if (index < 0) return false;
        cards.remove(index);
        if (save()) {
            if (cards.isEmpty()) pending.remove(to);
            return true;
        }
        cards.add(index, card);
        return false;
    }

    private boolean writeFailed;

    private boolean save() {
        YamlConfiguration y = new YamlConfiguration();
        long now = System.currentTimeMillis();
        sent.values().forEach(times -> times.removeIf(time -> now - time >= 86_400_000L));
        sent.values().removeIf(List::isEmpty);
        sent.forEach((id, times) -> y.set("sent." + id, times));
        y.set("inbox-only", inboxOnly.stream().map(UUID::toString).toList());
        blocked.forEach((id, senders) -> y.set("blocked." + id, senders.stream().map(UUID::toString).toList()));
        y.createSection("pending");
        pending.forEach((to, cards) -> y.set("pending." + to, cards.stream().map(c -> Map.of("map", c.map(), "from", c.from().toString(),
                "name", c.fromName(), "text", c.text(), "sent", c.sent())).toList()));
        try { files.write(file, y); writeFailed = false; return true; }
        catch (IOException | RuntimeException failure) {
            if (!writeFailed) java.util.logging.Logger.getLogger("VystormSnapshot").warning("Could not save postcards.yml: " + failure);
            writeFailed = true;
            return false;
        }
    }
}
