package at.esoren.vystormsnapshot.photo.storage;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.function.IntFunction;
import java.util.Set;
import java.util.HashSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** One atomic file per photographer. Outstanding film becomes refundable after a restart. Server thread only. Internal, not API. */
public final class PhotoPickup {
    /** Records film owed to a player. Server thread only. Internal, not API. */
    public record Refund(String material, int count) {}
    private final Path directory;
    /** Writes file contents atomically. Any thread. Internal, not API. */
    public interface Writer { void write(Path file, YamlConfiguration data) throws IOException; }
    private final Writer files;
    private final Set<UUID> developing = new HashSet<>();

    /** Internal, not API. */
    public PhotoPickup(Path directory, Writer files) {
        this.directory = directory;
        this.files = files;
    }

    private Path path(UUID owner) { return directory.resolve(owner + ".yml"); }

    private void write(UUID owner, YamlConfiguration data) throws IOException {
        Files.createDirectories(directory);
        files.write(path(owner), data);
    }

    private YamlConfiguration read(UUID owner) throws IOException {
        var data = new YamlConfiguration();
        if (Files.exists(path(owner))) {
            try { data.load(path(owner).toFile()); }
            catch (InvalidConfigurationException failure) { throw new IOException("Invalid pickup file for " + owner, failure); }
        }
        return data;
    }

    /** Internal, not API. */
    public synchronized UUID reserve(UUID owner, String material, int count) throws IOException {
        var data = read(owner);
        UUID ticket = UUID.randomUUID();
        String key = "film." + ticket;
        data.set(key + ".material", material);
        data.set(key + ".count", count);
        write(owner, data);
        developing.add(ticket);
        return ticket;
    }

    /** Internal, not API. */
    public synchronized void finish(UUID owner, UUID ticket, List<Integer> prints) throws IOException {
        var data = read(owner);
        var maps = new ArrayList<>(data.getIntegerList("prints"));
        maps.addAll(prints);
        data.set("prints", maps);
        if (ticket != null) data.set("film." + ticket, null);
        write(owner, data);
        developing.remove(ticket);
    }

    /** Internal, not API. */
    public synchronized List<Integer> maps(UUID owner) throws IOException { return read(owner).getIntegerList("prints"); }

    /** Internal, not API. */
    public synchronized void removeMaps(UUID owner, List<Integer> claimed) throws IOException {
        var data = read(owner);
        var maps = new ArrayList<>(data.getIntegerList("prints"));
        for (Integer map : claimed) maps.remove(map);
        data.set("prints", maps);
        write(owner, data);
    }

    /** Internal, not API. */
    public synchronized void returnFilm(UUID owner, UUID ticket, int amount) throws IOException {
        var data = read(owner);
        String key = "film." + ticket;
        int remaining = data.getInt(key + ".count") - amount;
        if (remaining < 0 || developing.contains(ticket)) throw new IOException("Invalid film refund " + ticket);
        if (remaining == 0) data.set(key, null);
        else data.set(key + ".count", remaining);
        write(owner, data);
    }

    /** Internal, not API. */
    public synchronized Map<UUID, Refund> refunds(UUID owner) throws IOException {
        var section = read(owner).getConfigurationSection("film");
        Map<UUID, Refund> out = new LinkedHashMap<>();
        if (section != null) for (String id : section.getKeys(false)) {
            UUID ticket;
            try { ticket = UUID.fromString(id); }
            catch (IllegalArgumentException invalid) { throw new IOException("Invalid film ticket " + id, invalid); }
            String material = section.getString(id + ".material");
            int count = section.getInt(id + ".count");
            if (material == null || count < 1 || count > 64) throw new IOException("Invalid film refund " + id);
            if (!developing.contains(ticket)) out.put(ticket, new Refund(material, count));
        }
        return out;
    }

    /** Groups items ready for collection. Server thread only. Internal, not API. */
    public record Claim(int film, int remainingFilm, int waiting) {}

    /** Internal, not API. */
    public synchronized Claim collect(Player player, IntFunction<ItemStack> print) throws IOException {
        UUID owner = player.getUniqueId();
        int returned = 0;
        var refunds = refunds(owner);
        int owed = refunds.values().stream().mapToInt(Refund::count).sum();
        for (var entry : refunds.entrySet()) {
            int slot = player.getInventory().firstEmpty();
            if (slot < 0) break;
            var refund = entry.getValue();
            Material material = Material.matchMaterial(refund.material());
            if (material == null) continue;
            int remaining = refund.count();
            while (remaining > 0 && slot >= 0) {
                int amount = Math.min(remaining, material.getMaxStackSize());
                returnFilm(owner, entry.getKey(), amount);
                player.getInventory().setItem(slot, new ItemStack(material, amount));
                remaining -= amount;
                slot = player.getInventory().firstEmpty();
            }
            returned += refund.count() - remaining;
        }
        List<Integer> waiting = maps(owner);
        if (waiting.isEmpty()) return new Claim(returned, owed - returned, 0);
        List<Integer> claimed = new ArrayList<>();
        Map<Integer, ItemStack> items = new LinkedHashMap<>();
        var storage = player.getInventory().getStorageContents().clone();
        for (int id : waiting) {
            var item = print.apply(id);
            if (item == null) continue;
            int free = -1;
            for (int slot = 0; slot < storage.length; slot++) {
                var existing = storage[slot];
                if (existing == null || existing.getType() == Material.AIR) {
                    if (free < 0) free = slot;
                } else if (existing.isSimilar(item) && existing.getAmount() < existing.getMaxStackSize()) {
                    free = slot;
                    item = existing.clone();
                    item.setAmount(existing.getAmount() + 1);
                    break;
                }
            }
            if (free < 0) continue;
            storage[free] = item;
            items.put(free, item);
            claimed.add(id);
        }
        if (!claimed.isEmpty()) {
            removeMaps(owner, claimed);
            items.forEach((slot, item) -> player.getInventory().setItem(slot, item));
        }
        return new Claim(returned, owed - returned, waiting.size() - claimed.size());
    }

    /** Internal, not API. */
    public synchronized void interrupted(UUID ticket) { developing.remove(ticket); }
}
