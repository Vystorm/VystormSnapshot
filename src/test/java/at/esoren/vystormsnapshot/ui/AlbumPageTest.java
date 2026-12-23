package at.esoren.vystormsnapshot.ui;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The album as an HTML page (1.28.0): pictures, buttons, paging and escaping, without a server. */
class AlbumPageTest {
    private static final AlbumPage.Labels L = new AlbumPage.Labels("Photo album", "No entries to show.", "Page 1/2", "Print this map",
            "Print whole photo", "Send as postcard", "Publish to gallery", "Previous page", "Next page", "Search captions", "All functions", "Print", "Cancel");

    private static AlbumPage.Photo single(int map) { return new AlbumPage.Photo(map, List.of(map), 1, "", "2026-12-23", false, "", "", ""); }

    @Test void givenSinglePhoto_whenRendered_thenItsPictureAndPrintButtonButNoWholePrint() {
        String html = AlbumPage.html(List.of(single(12)), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1));
        assertTrue(html.contains("src=\"photos/12.png\""), html);
        assertTrue(html.contains("id=\"print-12\""));
        assertFalse(html.contains("printall-12"));
    }

    @Test void givenBigPhoto_whenRendered_thenTilesSideBySideAndWholePrint() {
        var big = new AlbumPage.Photo(20, List.of(20, 21, 22, 23), 2, "", "2026-12-23", false, "1 paper", "4 paper", "Print all 4 maps for 4 paper?");
        String html = AlbumPage.html(List.of(big), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1));
        for (int map = 20; map <= 23; map++) assertTrue(html.contains("src=\"photos/" + map + ".png\""), "tile " + map);
        assertEquals(2, html.split("<tr class=\"tiles\"", -1).length - 1, "two rows of tiles");
        assertTrue(html.contains("id=\"printall-20\""));
        assertTrue(html.indexOf("photos/20.png") < html.indexOf("photos/21.png") && html.indexOf("photos/21.png") < html.indexOf("photos/22.png"));
    }

    @Test void givenCaptionWithMarkup_whenRendered_thenEscaped() {
        var photo = new AlbumPage.Photo(5, List.of(5), 1, "<b>\"hi\" & 'you'</b>", "2026-12-23", false, "", "", "");
        String html = AlbumPage.html(List.of(photo), 0, 1, L, new AlbumPage.Options(false, false, true, "<script>", -1));
        assertFalse(html.contains("<b>"));
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;b&gt;&quot;hi&quot; &amp; &#39;you&#39;&lt;/b&gt;"), html);
        assertTrue(html.contains("value=\"&lt;script&gt;\""));
    }

    @Test void givenTwoPages_whenOnFirstOrSecond_thenOnlyTheUsefulPageButton() {
        String first = AlbumPage.html(List.of(single(1)), 0, 2, L, new AlbumPage.Options(false, false, false, null, -1));
        assertTrue(first.contains("id=\"page-1\"")); assertFalse(first.contains("id=\"page--1\""));
        String second = AlbumPage.html(List.of(single(1)), 1, 2, L, new AlbumPage.Options(false, false, false, null, -1));
        assertTrue(second.contains("id=\"page-0\"")); assertFalse(second.contains("id=\"page-2\""));
    }

    @Test void givenNoPhotos_whenRendered_thenTheEmptyLine() {
        assertTrue(AlbumPage.html(List.of(), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1)).contains("No entries to show."));
    }

    @Test void givenPostcardsAndGallery_whenRendered_thenTheirButtonsOnlyWhereTheyApply() {
        var shown = new AlbumPage.Photo(7, List.of(7), 1, "", "d", true, "", "", "");
        String on = AlbumPage.html(List.of(single(6), shown), 0, 1, L, new AlbumPage.Options(true, true, false, null, -1));
        assertTrue(on.contains("id=\"postcard-6\"") && on.contains("id=\"postcard-7\""));
        assertTrue(on.contains("id=\"publish-6\""));
        assertFalse(on.contains("id=\"publish-7\""), "already in the gallery");
        String off = AlbumPage.html(List.of(single(6)), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1));
        assertFalse(off.contains("postcard-") || off.contains("publish-") || off.contains("name=\"q\""));
    }

    @Test void givenElementIds_whenParsed_thenActionAndMap() {
        assertEquals(new AlbumPage.Click("print-all", 20), AlbumPage.click("printall-20"));
        assertEquals(new AlbumPage.Click("print", 12), AlbumPage.click("print-12"));
        assertEquals(new AlbumPage.Click("page", 3), AlbumPage.click("page-3"));
        assertEquals(new AlbumPage.Click("search", -1), AlbumPage.click("search"));
        assertNull(AlbumPage.click("print-x"));
        assertNull(AlbumPage.click("delete-4"));
    }

    @Test void givenAnyPage_whenRendered_thenTheButtonToTheFullAlbumMenu() {
        String html = AlbumPage.html(List.of(), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1));
        assertTrue(html.contains("id=\"classic\""));
        assertEquals(new AlbumPage.Click("classic", -1), AlbumPage.click("classic"));
    }

    @Test void givenFilmCosts_whenRendered_thenThePriceIsOnThePrintButtons() {
        var big = new AlbumPage.Photo(20, List.of(20, 21, 22, 23), 2, "", "d", false, "1 paper", "4 paper", "Print all 4 maps for 4 paper?");
        String html = AlbumPage.html(List.of(big), 0, 1, L, new AlbumPage.Options(false, false, false, null, -1));
        assertTrue(html.contains("Print whole photo · 4 paper"), html);
        assertTrue(html.contains("Print this map · 1 paper"));
    }

    @Test void givenPrintAllClicked_whenRenderedForConfirmation_thenQuestionWithYesAndNoInsteadOfThePrintButtons() {
        var big = new AlbumPage.Photo(20, List.of(20, 21, 22, 23), 2, "", "d", false, "1 paper", "4 paper", "Print all 4 maps for 4 paper?");
        String html = AlbumPage.html(List.of(big), 0, 1, L, new AlbumPage.Options(false, false, false, null, 20));
        assertTrue(html.contains("Print all 4 maps for 4 paper?"));
        assertTrue(html.contains("id=\"confirmall-20\"") && html.contains("id=\"cancel\""));
        assertFalse(html.contains("id=\"printall-20\""));
        assertEquals(new AlbumPage.Click("confirm-all", 20), AlbumPage.click("confirmall-20"));
        assertEquals(new AlbumPage.Click("cancel", -1), AlbumPage.click("cancel"));
    }
}
