package at.esoren.vystormsnapshot;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.region.AreaFlag;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Checks whether a player may take a photograph. Server thread only. Internal, not API. */
public interface SnapshotFlags {
    String TAKE_PHOTOS = "take-photos";

    boolean mayTakePhoto(Player player);

    static SnapshotFlags register(API core, Plugin plugin, Lang lang) {
        if (CoreApi.has(CoreApi.Capability.AREA_FLAGS)) return new CoreFlags(core, plugin, lang);
        return player -> true;
    }

    /** Checks the Core area flag at the photographer’s location. Server thread only. */
    final class CoreFlags implements SnapshotFlags {
        private final AreaFlag takePhotos;

        private CoreFlags(API core, Plugin plugin, Lang lang) {
            String label = "area-flag." + TAKE_PHOTOS;
            takePhotos = core.area().flags().register(plugin, TAKE_PHOTOS, AreaFlag.Kind.PLAYER,
                    lang.ref(label), lang.ref(label + "-desc"));
        }

        public boolean mayTakePhoto(Player player) {
            return takePhotos.allowedOrTell(player, player.getLocation());
        }
    }
}
