package at.esoren.vystormsnapshot.ui;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;

import Vystorm.vystorm_core.screen.HtmlAction;
import Vystorm.vystorm_core.screen.HtmlScreenHandle;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Clicks on the HTML album (1.28.0) run the album's own flows. */
class AlbumHtmlTest {
    @Test void givenSendAsPostcard_whenClicked_thenTheNameAndThenTheGreetingAreAsked() {
        SnapshotPlugin plugin = mock(SnapshotPlugin.class);
        Album album = mock(Album.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(plugin.album()).thenReturn(album);
        when(album.entry(5)).thenReturn(new Album.Entry(5, id, "Me", "world", "", "2026-12-23", ""));
        when(plugin.postcardsOn(player)).thenReturn(true);
        when(plugin.off(player, Feature.ALBUM)).thenReturn(false);
        HtmlScreenHandle handle = mock(HtmlScreenHandle.class);
        when(handle.player()).thenReturn(player);
        new AlbumHtml(plugin).act(handle, new HtmlAction("postcard-5", "", HtmlAction.Kind.values()[0], "", Map.of()), new AlbumHtml.State(0, null));
        verify(handle).close();
        verify(plugin).postcardByName(eq(player), eq(5), isNull(), any());
    }
}
