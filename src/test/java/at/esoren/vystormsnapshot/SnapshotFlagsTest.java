package at.esoren.vystormsnapshot;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class SnapshotFlagsTest {
    @Test void missingCapabilityAlwaysAllowsPhotography() {
        var core = mock(API.class);
        var player = mock(Player.class);
        try (var api = mockStatic(CoreApi.class)) {
            assertTrue(SnapshotFlags.register(core, mock(Plugin.class), mock(Lang.class)).mayTakePhoto(player));
            api.verify(() -> CoreApi.has("area-flags"));
            verifyNoInteractions(core, player);
        }
    }

    @Test void photographyUsesTheStandingLocationAndReturnsCoresDecision() {
        var core = mock(API.class, RETURNS_DEEP_STUBS);
        var owner = mock(Plugin.class);
        var lang = mock(Lang.class);
        var player = mock(Player.class);
        var feet = new Location(null, 3, 64, 5);
        when(player.getLocation()).thenReturn(feet);
        when(lang.ref("area-flag.take-photos")).thenReturn("label");
        when(lang.ref("area-flag.take-photos-desc")).thenReturn("description");
        try (var api = mockStatic(CoreApi.class)) {
            api.when(() -> CoreApi.has("area-flags")).thenReturn(true);
            var flags = SnapshotFlags.register(core, owner, lang);
            var flag = core.area().flags().register(owner, "take-photos",
                    Vystorm.vystorm_core.region.AreaFlag.Kind.PLAYER, "label", "description");
            when(flag.allowedOrTell(player, feet)).thenReturn(false, true);
            assertFalse(flags.mayTakePhoto(player));
            assertTrue(flags.mayTakePhoto(player));
        }
    }
}
