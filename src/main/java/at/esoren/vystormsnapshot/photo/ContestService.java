package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.contest.internal.ContestDuration;
import at.esoren.vystormsnapshot.photo.storage.PhotoContest;
import at.esoren.vystormsnapshot.ui.ContestMenu;
import at.esoren.vystormsnapshot.ui.Gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Runs contest entries, voting, settlement and rewards. Server thread only. Internal, not API. */
public final class ContestService {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public ContestService(SnapshotPlugin plugin) { this.plugin = plugin; }

    final Map<String, Long> pendingContestEnds = new java.util.concurrent.ConcurrentHashMap<>();

    // ---- photo contest ----


    /** Internal, not API. */
    public boolean activeContest() { return plugin.contestEnabled() && plugin.contest().running(System.currentTimeMillis()); }

    /** Internal, not API. */
    public String contestTitle(CommandSender sender) {
        if (plugin.contest().theme() == null) return plugin.language().plain(sender, "commands.snapshot.sub.contest.description");
        long minutes = Math.max(0, (plugin.contest().ends() - System.currentTimeMillis() + 59_999) / 60_000);
        return plugin.language().plain(sender, "contest.title", "theme", plugin.contest().theme(), "time", ContestDuration.format(minutes));
    }

    /** Internal, not API. */
    public void openContest(Player player) {
        if (plugin.openPanel(player, "contest", 0, null, null, null, null, false)) return;
        openContestChest(player);
    }

    /** Internal, not API. */
    public void openContestChest(Player player) { openContestChest(player, 0); }

    /** Internal, not API. */
    public void openContestChest(Player player, int page) {
        if (!plugin.contestEnabled()) { plugin.language().send(player, "feature-off"); return; }
        long now = System.currentTimeMillis();
        if (!plugin.contest().running(now)) {
            var last = plugin.contest().last();
            if (last.isPresent() && last.get().map() >= 0) plugin.language().send(player, "contest.none-last", "theme", last.get().theme(), "player", last.get().name(), "votes", last.get().votes());
            else plugin.language().send(player, "contest.none");
            return;
        }
        player.openInventory(ContestMenu.entries(plugin.core().compat().platform(), plugin, plugin.language(), player, plugin.contest(), page));
    }

    /** Internal, not API. */
    public void openContestPicker(Player player) {
        if (!plugin.galleryOn(player)) { plugin.language().send(player, "gallery-required"); return; }
        if (plugin.openPanel(player, "contest-picker", 0, null, null, null, null, false)) return;
        openContestPickerChest(player);
    }

    void openContestPickerChest(Player player) { openContestPickerChest(player, 0); }

    /** Internal, not API. */
    public void openContestPickerChest(Player player, int page) {
        if (!plugin.galleryOn(player)) { plugin.language().send(player, "gallery-required"); return; }
        if (!activeContest()) { openContest(player); return; }
        List<Integer> own = new ArrayList<>();
        for (Gallery.Exhibit e : plugin.gallery().order(false, player.getUniqueId())) own.add(e.map);
        if (own.isEmpty()) { player.closeInventory(); plugin.language().send(player, "contest.no-photos"); return; }
        player.openInventory(ContestMenu.picker(plugin.core().compat().platform(), plugin, plugin.language(), player, own, page));
    }

    /** Internal, not API. */
    public void contestEnter(Player player, int map) { contestEnter(player, map, true); }

    /** Internal, not API. */
    public String contestEnter(Player player, int map, boolean reopen) {
        if (!plugin.galleryOn(player) || !activeContest()) { plugin.language().send(player, "contest.enter-closed"); return "closed"; }
        Gallery.Exhibit exhibit = plugin.gallery().exhibit(map);
        if (exhibit == null || !exhibit.photographer.equals(player.getUniqueId())) return "taken";
        PhotoContest.Entry old = plugin.contest().entries().stream().filter(e -> e.photographer.equals(player.getUniqueId())).findFirst().orElse(null);
        if (old != null && old.map != map) {
            long round = plugin.contest().round();
            int votes = old.votes.size();
            plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("contest.enter-button"),
                    plugin.language().plain(player, "replace-entry", "map", old.map, "votes", votes),
                    () -> {
                        if (!activeContest() || !plugin.galleryOn(player) || plugin.gallery().exhibit(map) != exhibit || plugin.contest().round() != round) return;
                        if (!plugin.contest().entries().contains(old) || old.votes.size() != votes) { contestEnter(player, map, true); return; }
                        saveEntry(player, map, true);
                    }, () -> openContestPicker(player), plugin::galleryOn);
            return "pending";
        }
        return saveEntry(player, map, reopen);
    }

    private String saveEntry(Player player, int map, boolean reopen) {
        String result = plugin.contest().enter(map, player.getUniqueId(), player.getName(), System.currentTimeMillis());
        plugin.language().send(player, result.equals("unavailable") ? "storage-error" : "contest.enter-" + result);
        if (reopen) openContest(player);
        return result;
    }

    /** Internal, not API. */
    public String contestVote(Player player, int map) {
        String result = plugin.contest().vote(map, player.getUniqueId(), System.currentTimeMillis());
        if (result.equals("voted")) player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
        else plugin.core().compat().platform().sendActionBar(player, plugin.language().component(player, result.equals("unavailable") ? "storage-error" : "contest.vote-" + result));
        return result;
    }

    /** {@code /snapshot contest start <hours> <theme>} and {@code /snapshot contest end}. Internal, not API. */
    public void contestAdmin(CommandSender sender, String action, String hours, String theme) {
        if (!plugin.contestEnabled()) { plugin.language().send(sender, "feature-off"); return; }
        if ("end".equals(action)) {
            requestContestEnd(sender, hours);
            return;
        }
        double h;
        try { h = Double.parseDouble(hours == null ? "" : hours.replace(',', '.')); } catch (NumberFormatException bad) { h = -1; }
        String clean = theme == null ? "" : theme.replace('§', '&').strip();
        if (h < 0.25 || h > 24 * 14 || clean.isEmpty() || clean.length() > 48) { plugin.language().send(sender, "contest.start-usage"); return; }
        if (!plugin.settings.galleryEnabled || plugin.gallery().broken() != null) { plugin.language().send(sender, "gallery-required"); return; }
        if (!plugin.contest().start(clean, System.currentTimeMillis(), (long) (h * 3_600_000L))) { plugin.language().send(sender, plugin.contest().theme() == null ? "storage-error" : "contest.already"); return; }
        for (Player online : Bukkit.getOnlinePlayers()) if (online.hasPermission("vystormsnapshot.use"))
            plugin.language().send(online, "contest.started", "theme", clean, "time", ContestDuration.format(Math.round(h * 60)));
        if (!(sender instanceof Player)) plugin.language().send(sender, "contest.started", "theme", clean, "time", ContestDuration.format(Math.round(h * 60)));
    }

    private void requestContestEnd(CommandSender sender, String confirmation) {
        if (plugin.contest().theme() == null) { plugin.language().send(sender, "contest.none"); return; }
        long round = plugin.contest().round();
        if (sender instanceof Player player) {
            plugin.core().dialogs().confirm(plugin.host, player, plugin.language().ref("qol.end"), contestTitle(sender),
                    () -> settleConfirmedContest(player, round), () -> {},
                    who -> who.hasPermission("vystormsnapshot.admin") && plugin.contestEnabled());
        } else if ("confirm".equalsIgnoreCase(confirmation) && Objects.equals(pendingContestEnds.remove(sender.getName()), round)) {
            settleConfirmedContest(sender, round);
        } else {
            pendingContestEnds.put(sender.getName(), round);
            plugin.language().send(sender, "qol.end-console", "contest", contestTitle(sender));
        }
    }

    private void settleConfirmedContest(CommandSender sender, long round) {
        if (!sender.hasPermission("vystormsnapshot.admin") || !plugin.contestEnabled() || plugin.contest().round() != round) return;
        PhotoContest.Result result = finishContest();
        if (result == null) { plugin.language().send(sender, "storage-error"); return; }
        if (!(sender instanceof Player) && result != null) plugin.language().send(sender, result.map() < 0 ? "contest.ended-empty" : "contest.winner",
                "theme", result.theme(), "player", result.name(), "votes", result.votes());
    }

    /** Internal, not API. */
    public void contestTick() { if (plugin.contest() != null && plugin.contestEnabled() && plugin.contest().due(System.currentTimeMillis())) finishContest(); }

    /** Closes the contest, announces the winner (chat, Core news) and pays the reward. */
    private PhotoContest.Result finishContest() {
        pendingContestEnds.clear();
        int award = plugin.contest().entries().isEmpty() ? 0 : Math.clamp(plugin.host.getConfig().getInt("contest.reward-xp", 100), 0, 100_000);
        var entrants = plugin.contest().entries().stream().map(e -> e.photographer).collect(java.util.stream.Collectors.toSet());
        PhotoContest.Result result = plugin.contest().close(award);
        if (result == null) return null;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!entrants.contains(online.getUniqueId()) && !plugin.preference(online, "contest-news", false)
                    && !(result.map() >= 0 && plugin.on(Feature.PUBLIC_RESULTS) && online.hasPermission("vystormsnapshot.use"))) continue;
            if (result.map() < 0) plugin.language().send(online, "contest.ended-empty", "theme", result.theme());
            else plugin.language().send(online, "contest.winner", "theme", result.theme(), "player", result.name(), "votes", result.votes());
        }
        if (result.map() < 0) return result;
        if (plugin.on(Feature.PUBLIC_RESULTS)) try {
            plugin.core().message().news().post(plugin.host, plugin.language().plain(Bukkit.getConsoleSender(), "contest.news-title", "theme", result.theme()),
                    plugin.language().plain(Bukkit.getConsoleSender(), "contest.news-text", "player", result.name(), "votes", result.votes()));
        } catch (RuntimeException noNews) { plugin.host.getLogger().fine("Contest news not posted: " + noNews); }
        Player winner = Bukkit.getPlayer(result.photographer());
        if (winner != null) SnapshotThreads.onThread(plugin, winner, () -> { // the experience on the winner's thread (Folia)
            int xp = plugin.contest().claimXp(winner.getUniqueId());
            if (xp > 0) winner.giveExp(xp);
        });
        for (String command : plugin.host.getConfig().getStringList("contest.reward-commands")) {
            String line = command.replace("{player}", result.name()).strip();
            if (line.startsWith("/")) line = line.substring(1);
            if (line.isEmpty()) continue;
            if (plugin.tasks() != null) plugin.tasks().console(line); // through Core: the global thread on Folia
            else plugin.host.getServer().dispatchCommand(plugin.host.getServer().getConsoleSender(), line);
        }
        if (winner == null) plugin.core().message().inbox().send(plugin.host, result.photographer(), "contest.won-inbox", "theme", result.theme(), "votes", result.votes());
        return result;
    }
}
