package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.ui.AlbumChest;
import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.photo.storage.Postcards;
import at.esoren.vystormsnapshot.ui.Album;
import at.esoren.vystormsnapshot.ui.SnapshotPicks;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

/** Manages captions, postcard composition, delivery and inbox preferences. Server thread only. Internal, not API. */
public final class PostcardService {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public PostcardService(SnapshotPlugin plugin) { this.plugin = plugin; }

    /** Captions belong to the album record, so future prints and gallery icons share the same text. Internal, not API. */
    public void caption(Player player, String text) {
        if (plugin.off(player, Feature.CAPTIONS)) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (!(held.getItemMeta() instanceof MapMeta meta) || !meta.hasMapView() || meta.getMapView() == null) {
            plugin.language().send(player, "caption-missing");
            return;
        }
        int map = meta.getMapView().getId();
        SnapshotPlugin.Msg result = caption(player, map, text);
        if (result.ok()) {
            plugin.core().compat().platform().lore(meta, plugin.core().compat().platform().lore(AlbumChest.icon(plugin.core().compat().platform(), meta.getMapView(), plugin.album().entry(map), plugin.language(), player)));
            held.setItemMeta(meta);
        }
        plugin.send(player, result);
    }

    /** captions.enabled: the caption field of the album menu (1.22.0). Internal, not API. */
    public boolean captionsOn() { return plugin.on(Feature.CAPTIONS); }

    /** {@code /snapshot caption} for a photo of the album menu (1.22.0): same checks and texts, no held print needed. Internal, not API. */
    public SnapshotPlugin.Msg caption(Player player, int map, String text) {
        if (!plugin.on(Feature.CAPTIONS)) return new SnapshotPlugin.Msg(false, "feature-off");
        Album.Caption result = plugin.album().caption(map, player.getUniqueId(), text, plugin.settings.captionMax);
        if (result != Album.Caption.SAVED)
            return new SnapshotPlugin.Msg(false, "caption-" + result.name().toLowerCase(Locale.ROOT).replace('_', '-'), "max", Integer.toString(plugin.settings.captionMax));
        return new SnapshotPlugin.Msg(true, plugin.album().entry(map).caption().isEmpty() ? "caption-cleared" : "caption-saved");
    }

    /** Internal, not API. */
    public int captionMax() { return plugin.settings.captionMax; }

    // ---- postcards ----

    boolean postcardsEnabled() { return plugin.on(Feature.POSTCARDS) && plugin.host.getConfig().getBoolean(Feature.POSTCARDS.path, true); }

    /** {@code /snapshot postcard PLAYER [greeting]}: sends a copy of the held photo. Internal, not API. */
    public void postcard(Player sender, String to, String greeting) {
        if (!postcardsEnabled()) { plugin.language().send(sender, "feature-off"); return; }
        ItemStack held = sender.getInventory().getItemInMainHand();
        if (!(held.getItemMeta() instanceof MapMeta meta) || !meta.hasMapView() || meta.getMapView() == null || plugin.album().entry(meta.getMapView().getId()) == null) {
            plugin.language().send(sender, "postcard.no-photo"); return;
        }
        plugin.send(sender, postcard(sender, meta.getMapView().getId(), byName(to), to, greeting));
    }

    /** A player by the name typed (command, the menu's name prompt); null when the server does not know it. */
    org.bukkit.OfflinePlayer byName(String name) {
        // Core's platform part: Bukkit.getOfflinePlayerIfCached is Paper API, Spigot has no such method
        return name == null || name.isBlank() ? null : plugin.core().compat().platform().getOfflinePlayerIfCached(name.strip());
    }

    /** A player the menu's player picker chose. Internal, not API. */
    public org.bukkit.OfflinePlayer byId(UUID id) { return id == null ? null : Bukkit.getOfflinePlayer(id); }

    /** The postcard button of the album menu: postcards on and the command's permission (1.22.0). Internal, not API. */
    public boolean postcardsOn(Player player) { return postcardsEnabled() && player.hasPermission("vystormsnapshot.postcard"); }

    /**
     * Sends a copy of photo {@code map} as a postcard: the code of {@code /snapshot postcard}, shared by the command
     * (the held photo) and the album menu (1.22.0). {@code to} is the name for the "unknown player" line.
     * Internal, not API.
     */
    public SnapshotPlugin.Msg postcard(Player sender, int map, org.bukkit.OfflinePlayer target, String to, String greeting) {
        if (!postcardsEnabled()) return new SnapshotPlugin.Msg(false, "feature-off");
        if (plugin.album().entry(map) == null) return new SnapshotPlugin.Msg(false, "postcard.no-photo");
        if (target == null || (!target.hasPlayedBefore() && !target.isOnline())) return new SnapshotPlugin.Msg(false, "postcard.unknown", "player", to == null ? "?" : to);
        if (target.getUniqueId().equals(sender.getUniqueId())) return new SnapshotPlugin.Msg(false, "postcard.self");
        if (plugin.postcards().blocked(target.getUniqueId(), sender.getUniqueId())) return new SnapshotPlugin.Msg(false, "postcard-blocked");
        String text = Postcards.clean(greeting);
        if (text == null) return new SnapshotPlugin.Msg(false, "postcard.too-long", "max", Postcards.MAX_TEXT);
        long now = System.currentTimeMillis();
        int perDay = Math.clamp(plugin.host.getConfig().getInt("postcards.per-day", 10), 1, 1000);
        if (!sender.hasPermission("vystormsnapshot.admin") && !plugin.postcards().mayBeSent(sender.getUniqueId(), now, perDay)) return new SnapshotPlugin.Msg(false, "postcard-limit-time", "max", perDay, "minutes", plugin.postcards().minutesUntilAllowed(sender.getUniqueId(), now, perDay));
        Postcards.Card card = new Postcards.Card(plugin.album().set(map).getFirst(), sender.getUniqueId(), sender.getName(), text, now);
        Player online = target.getPlayer();
        if (plugin.postcards().pending(target.getUniqueId()) >= Postcards.MAX_PENDING) return new SnapshotPlugin.Msg(false, "postcard.mailbox-full", "player", target.getName());
        if (!plugin.postcards().keep(target.getUniqueId(), card, true)) return new SnapshotPlugin.Msg(false, "storage-error");
        if (online == null || plugin.postcards().inboxOnly(target.getUniqueId()) || !deliver(online, card, true, true)) {
            if (online != null) plugin.language().send(online, "postcard.waiting", "count", plugin.postcards().pending(online.getUniqueId()));
            else try { plugin.core().message().inbox().send(plugin.host, target.getUniqueId(), "postcard.inbox", "player", sender.getName()); }
            catch (RuntimeException noInbox) { plugin.host.getLogger().fine("Inbox unavailable: " + noInbox); }
        }
        return new SnapshotPlugin.Msg(true, "postcard.sent", "player", target.getName() == null ? to : target.getName());
    }

    /** Core's player picker (Core 0.71.0); older Cores ask for the name in a text prompt. Internal, not API. */
    public boolean playerPicker() { return CoreApi.has("player-picker"); }

    /**
     * "Send as postcard" from the album chest (Q on a photo): player through the picker (or a typed name), then the
     * optional greeting, then {@code back} opens the chest again.
     * Internal, not API.
     */
    public void postcardFromChest(Player player, int map, Runnable back) {
        Album.Entry photo = plugin.album().entry(map);
        if (!postcardsOn(player) || photo == null || !photo.photographer().equals(player.getUniqueId())) { plugin.language().send(player, "denied"); return; }
        player.closeInventory();
        if (playerPicker()) {
            try { SnapshotPicks.postcardFromChest(plugin.core(), plugin, plugin.language(), player, map, back); return; }
            catch (LinkageError olderCore) { plugin.host.getLogger().fine("Player picker not available: " + olderCore); }
        }
        postcardByName(player, map, null, back);
    }

    /** No picker: the name in a Core text prompt; {@code greeting} null = ask for it afterwards too. Internal, not API. */
    public void postcardByName(Player player, int map, String greeting, Runnable back) {
        prompt(player, "panel.postcard-player-prompt", "", "/snapshot postcard PLAYER [TEXT]", name -> {
            if (name.isBlank()) { back.run(); return; }
            if (greeting == null) greetingThenSend(player, map, byName(name), name.strip(), back);
            else { plugin.send(player, postcard(player, map, byName(name), name.strip(), greeting)); back.run(); }
        }, back);
    }

    /** The optional greeting, then the card goes out and {@code back} runs. Internal, not API. */
    public void greetingThenSend(Player player, int map, org.bukkit.OfflinePlayer target, String name, Runnable back) {
        prompt(player, "panel.postcard-text-prompt", "", "/snapshot postcard PLAYER [TEXT]", text -> {
            plugin.send(player, postcard(player, map, target, name, text));
            back.run();
        }, back);
    }

    /** "Edit caption" from the album chest (Ctrl+Q on a photo): the caption in a text prompt, then the chest again. Internal, not API. */
    public void captionFromChest(Player player, int map, Runnable back) {
        Album.Entry photo = plugin.album().entry(map);
        if (!captionsOn() || photo == null || !photo.photographer().equals(player.getUniqueId())) { plugin.language().send(player, "denied"); return; }
        player.closeInventory();
        prompt(player, "panel.caption-prompt", photo.caption(), "/snapshot caption TEXT", text -> {
            plugin.send(player, caption(player, map, text));
            back.run();
        }, back);
    }

    /** A Core text prompt; on Cores that cannot show one the command is named instead. Internal, not API. */
    public void prompt(Player player, String questionKey, String initial, String command, java.util.function.Consumer<String> submit, Runnable cancel) {
        try {
            plugin.core().dialogs().prompt(plugin.host, player, plugin.language().ref("menu-album"), plugin.language().ref(questionKey), initial == null ? "" : initial,
                    text -> { if (player.isOnline() && plugin.host.isEnabled()) submit.accept(text == null ? "" : text); },
                    () -> { if (player.isOnline() && plugin.host.isEnabled()) cancel.run(); }, Player::isOnline);
        } catch (RuntimeException | LinkageError noDialog) {
            plugin.host.getLogger().fine("Text prompt not available: " + noDialog);
            plugin.language().send(player, "panel.prompt-failed", "command", command);
        }
    }

    /** {@code /snapshot postcards}: takes waiting postcards into free inventory slots. Internal, not API. */
    public void collectPostcards(Player player, boolean manual) {
        if (!postcardsEnabled()) { if (manual) plugin.language().send(player, "feature-off"); return; }
        int waiting = plugin.postcards().pending(player.getUniqueId());
        if (waiting == 0) { if (manual) plugin.language().send(player, "postcard.none"); return; }
        for (Postcards.Card card : plugin.postcards().waiting(player.getUniqueId())) {
            if (player.getInventory().firstEmpty() < 0) break;
            deliver(player, card, true);
        }
        int left = waitingPostcards(player);
        if (waiting > left) {
            player.playSound(player.getLocation(), "minecraft:item.book.page_turn", 0.8f, 1.1f);
            plugin.language().send(player, "postcard-collected", "count", waiting - left);
        }
        if (manual || left > 0) plugin.language().send(player, "qol.remaining", "count", left);
    }

    /** Internal, not API. */
    public void postcardMode(Player player, String option, String name) {
        if (!postcardsOn(player)) { plugin.language().send(player, "feature-off"); return; }
        boolean saved;
        switch (option.toLowerCase(Locale.ROOT)) {
            case "auto", "inbox" -> saved = plugin.postcards().deliveryMode(player.getUniqueId(), option.equalsIgnoreCase("inbox"));
            case "block", "unblock" -> {
                var target = name == null ? null : plugin.core().compat().platform().getOfflinePlayerIfCached(name);
                if (target == null) { plugin.language().send(player, "unknown-player"); return; }
                saved = plugin.postcards().block(player.getUniqueId(), target.getUniqueId(), option.equalsIgnoreCase("block"));
            }
            default -> { player.sendMessage("/snapshot postcards auto|inbox|block PLAYER|unblock PLAYER"); return; }
        }
        if (saved) player.sendMessage("✓ " + option + (name == null ? "" : " " + name));
        else plugin.language().send(player, "storage-error");
    }

    /** Internal, not API. */
    public int waitingPostcards(Player player) { return plugin.postcards().pending(player.getUniqueId()); }

    private boolean deliver(Player player, Postcards.Card card, boolean queued) {
        return deliver(player, card, queued, !queued);
    }

    private boolean deliver(Player player, Postcards.Card card, boolean queued, boolean announce) {
        int slot = player.getInventory().firstEmpty();
        if (slot < 0) return false;
        MapView view = Bukkit.getMap(card.map());
        if (view == null) return false;
        ItemStack item = AlbumChest.icon(plugin.core().compat().platform(), view, plugin.album().entry(card.map()), plugin.language(), player);
        List<net.kyori.adventure.text.Component> lore = new ArrayList<>(java.util.Optional.ofNullable(plugin.core().compat().platform().lore(item)).orElse(List.of()));
        lore.addFirst(plugin.language().component(player, "postcard.lore", "player", card.fromName()).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        if (!card.text().isEmpty()) lore.add(1, net.kyori.adventure.text.Component.text("„" + card.text() + "“").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, true));
        if (plugin.album().set(card.map()).size() > 1) lore.add(plugin.language().component(player, "postcard-preview"));
        plugin.core().compat().platform().lore(item, lore);
        plugin.core().compat().platform().editMeta(item, meta -> meta.getPersistentDataContainer().set(new NamespacedKey(plugin.host, "postcard"), PersistentDataType.BYTE, (byte) 1));
        player.getInventory().setItem(slot, item);
        if (queued && !plugin.postcards().acknowledge(player.getUniqueId(), card)) {
            player.getInventory().setItem(slot, null);
            return false;
        }
        if (!announce) return true;
        plugin.language().send(player, card.text().isEmpty() ? "postcard.received" : "postcard.received-text", "player", card.fromName(), "text", card.text());
        player.playSound(player.getLocation(), "minecraft:item.book.page_turn", 0.8f, 1.1f);
        return true;
    }
}
