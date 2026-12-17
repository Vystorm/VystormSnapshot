package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;

import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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
import org.bukkit.persistence.PersistentDataType;

/** Routes camera events and player lifecycle notifications. Server thread only. Internal, not API. */
public final class CameraListener implements Listener {
    private final SnapshotPlugin plugin;

    /** Internal, not API. */
    public CameraListener(SnapshotPlugin plugin) { this.plugin = plugin; }

    @EventHandler public void onPanelQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        plugin.forgetPanels(event.getPlayer().getUniqueId());
    }

    public void onEquip(org.bukkit.event.player.PlayerItemHeldEvent event) {
        ItemStack camera = event.getPlayer().getInventory().getItem(event.getNewSlot());
        if (plugin.isCamera(camera)) plugin.cameras.describe(camera, event.getPlayer());
    }

    public void onCraft(org.bukkit.event.inventory.PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (plugin.isCamera(result) && !event.getViewers().isEmpty() && event.getViewers().getFirst() instanceof Player player) {
            plugin.cameras.describe(result, player);
            event.getInventory().setResult(result);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        // swap-hand key (F) with the camera in the main hand opens the camera menu instead of moving it
        if (!plugin.settings.menuKey || !plugin.preference(event.getPlayer(), "swap-menu", true) || !plugin.isCamera(event.getPlayer().getInventory().getItemInMainHand())) return;
        if (!event.getPlayer().hasPermission("vystormsnapshot.use")) return;
        event.setCancelled(true);
        plugin.openCameraMenu(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (plugin.on(Feature.CRAFTABLE)) event.getPlayer().discoverRecipe(plugin.recipeKey());
        if(plugin.textures.playerSkins)plugin.textures.assets.request(event.getPlayer());
        Player joined = event.getPlayer();
        if (plugin.preference(joined, "timer-pending", false)) {
            plugin.preference(joined, "timer-pending", false, false);
            plugin.language().send(joined, "timer-cancelled");
        }
        plugin.lab.collectPrints(joined);
        int prize = plugin.contest().claimXp(joined.getUniqueId());
        if (prize > 0) joined.giveExp(prize);
        if (plugin.postcards() != null && plugin.mail.postcardsEnabled() && !plugin.postcards().inboxOnly(joined.getUniqueId()) && plugin.postcards().pending(joined.getUniqueId()) > 0)
            plugin.tasks().entityLater(joined, 60L, () -> { if (joined.isOnline()) plugin.collectPostcards(joined, false); });
    }

    @EventHandler
    public void onSkinQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        synchronized (plugin.lab.queue) { plugin.lab.queue.remove(event.getPlayer().getUniqueId()); }
        plugin.shutter.formatWarnings.remove(event.getPlayer().getUniqueId());
        plugin.shutter.timerRunning.remove(event.getPlayer().getUniqueId());
        plugin.textures.assets.forget(event.getPlayer().getUniqueId());
        plugin.textures.textureHinted.remove(event.getPlayer().getUniqueId());
    }

    /**
     * Using the camera goes through Core's stages, so Core decides when it runs among all Vystorm plugins: it is the
     * plugin's own feature (ACT), after every protection. It also takes clicks that arrive cancelled, because a click
     * into the air always does.
     * Internal, not API.
     */
    public void handleSharedEvents(EventStages stages) {
        stages.handle(plugin.host, PlayerInteractEvent.class, EventStage.ACT, true, this::onUse);
        stages.handle(plugin.host, org.bukkit.event.player.PlayerItemHeldEvent.class, EventStage.ACT, this::onEquip);
        stages.handle(plugin.host, org.bukkit.event.inventory.PrepareItemCraftEvent.class, EventStage.ACT, this::onCraft);
    }

    /** Stage ACT, registered in {@link #handleSharedEvents} for cancelled clicks too. */
    public void onUse(PlayerInteractEvent event) {
        if (!plugin.on(Feature.CAMERA)) return; // camera.enabled off: the camera is an ordinary item
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack held = event.getItem();
        if (held != null && held.getType() == Material.FILLED_MAP && event.getPlayer().isSneaking()
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && held.getItemMeta() instanceof org.bukkit.inventory.meta.MapMeta meta && meta.getMapView() != null
                && meta.getPersistentDataContainer().has(new NamespacedKey(plugin.host, "postcard"), PersistentDataType.BYTE)) {
            event.setCancelled(true);
            plugin.preview(event.getPlayer(), meta.getMapView().getId(), who -> who.isOnline() && plugin.mail.postcardsEnabled(), () -> {});
            return;
        }
        if (!plugin.isCamera(held)) return;
        Action action = event.getAction();
        boolean left = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (right && event.getPlayer().isSneaking() && plugin.on(Feature.CAMERA_MENU)) {
            event.setCancelled(true);
            if (!event.getPlayer().hasPermission("vystormsnapshot.use")) { plugin.language().send(event.getPlayer(), "denied"); return; }
            plugin.openCameraMenu(event.getPlayer());
            return;
        }
        if (plugin.settings.leftClick ? !left : !right) return;
        if (!plugin.flags().mayTakePhoto(event.getPlayer())) return;
        event.setCancelled(true);
        plugin.shoot(event.getPlayer());
    }

    @EventHandler
    public void onMapLoad(MapInitializeEvent event) { plugin.lab.attach(event.getMap()); }
}
