package at.esoren.vystormsnapshot.ui;

import java.util.List;

/**
 * The album as an HTML page for Core's HTML screens (1.28.0): the player's photos as their stored pictures
 * ({@code photos/<map>.png} in the data folder), big photos as their tiles side by side, with the album's buttons.
 * Builds text only, no server calls; every value from players is escaped. Any thread. Internal, not API.
 */
public final class AlbumPage {
    /** Photos per page: three across, two down. Internal, not API. */
    public static final int PER_PAGE = 6;
    /** Width and height of one photo's picture in page pixels. */
    static final int PICTURE = 128;

    /** One photo of the page: its first map, all its maps in order, maps across, caption, date, already in the gallery. Internal, not API. */
    public record Photo(int map, List<Integer> tiles, int across, String caption, String date, boolean shown,
                        String printCost, String printAllCost, String confirmAll) {}

    /** The texts of the page in the viewer's language (plain, unescaped). Internal, not API. */
    public record Labels(String title, String empty, String page, String print, String printAll, String postcard, String publish,
                         String previous, String next, String search, String classic, String yes, String no) {}

    /** Which parts are on: postcards, gallery, caption search, and the search text now. Internal, not API. */
    public record Options(boolean postcards, boolean gallery, boolean search, String query, int confirm) {}

    /** A click on the page: the album action ({@code print}, {@code print-all}, {@code postcard}, {@code publish}, {@code page}, {@code search}) and its number (-1 for none). Internal, not API. */
    public record Click(String action, int value) {}

    private AlbumPage() {}

    /** The page with {@code photos} (this page only), page {@code page} of {@code pages} (from 0). Internal, not API. */
    public static String html(List<Photo> photos, int page, int pages, Labels l, Options o) {
        StringBuilder b = new StringBuilder(4096);
        b.append("<html><head><title>").append(escape(l.title())).append("</title></head><body>");
        b.append("<div class=\"head\"><span class=\"title\">").append(escape(l.title())).append("</span>");
        if (pages > 1) b.append(" <span class=\"muted\">").append(escape(l.page())).append("</span>");
        // review fix: everything the album menu offers beyond this page (captions, tiles, world filter ...) stays one click away
        b.append(" <button id=\"classic\" class=\"quiet\">").append(escape(l.classic())).append("</button>");
        b.append("</div>");
        if (o.search()) {
            b.append("<form class=\"search\"><input type=\"text\" name=\"q\" value=\"").append(escape(o.query() == null ? "" : o.query()))
                    .append("\" placeholder=\"").append(escape(l.search())).append("\"> <button type=\"submit\" id=\"search\">")
                    .append(escape(l.search())).append("</button></form>");
        }
        if (photos.isEmpty()) b.append("<p class=\"muted\">").append(escape(l.empty())).append("</p>");
        else {
            b.append("<table class=\"grid\">");
            for (int i = 0; i < photos.size(); i++) {
                if (i % 3 == 0) b.append(i == 0 ? "<tr class=\"grid\">" : "</tr><tr class=\"grid\">");
                b.append("<td class=\"card\">");
                photo(b, photos.get(i), l, o);
                b.append("</td>");
            }
            b.append("</tr></table>");
        }
        if (pages > 1) {
            b.append("<div class=\"pages\">");
            if (page > 0) b.append("<button id=\"page-").append(page - 1).append("\">").append(escape(l.previous())).append("</button> ");
            if (page < pages - 1) b.append("<button id=\"page-").append(page + 1).append("\">").append(escape(l.next())).append("</button>");
            b.append("</div>");
        }
        return b.append("</body></html>").toString();
    }

    private static void photo(StringBuilder b, Photo p, Labels l, Options o) {
        int across = Math.max(1, Math.min(p.across(), p.tiles().size()));
        int rows = (p.tiles().size() + across - 1) / across;
        int tile = Math.max(8, PICTURE / Math.max(across, rows));
        b.append("<table class=\"picture\">");
        for (int r = 0; r < rows; r++) {
            b.append("<tr class=\"tiles\">");
            for (int c = 0; c < across; c++) {
                int index = r * across + c;
                b.append("<td>");
                if (index < p.tiles().size()) b.append("<img src=\"photos/").append(p.tiles().get(index)).append(".png\" width=\"")
                        .append(tile).append("\" height=\"").append(tile).append("\">");
                b.append("</td>");
            }
            b.append("</tr>");
        }
        b.append("</table>");
        b.append("<div class=\"date\">").append(escape(p.date())).append("</div>");
        if (!p.caption().isBlank()) b.append("<div class=\"caption\">").append(escape(p.caption())).append("</div>");
        b.append("<div class=\"buttons\">");
        if (o.confirm() == p.map()) {
            // review fix: a whole big photo costs one film per map; ask first
            b.append("<div class=\"confirm\">").append(escape(p.confirmAll())).append("</div>");
            button(b, "confirmall-" + p.map(), l.yes(), "primary");
            button(b, "cancel", l.no(), "");
            b.append("</div>");
            return;
        }
        if (p.tiles().size() > 1) button(b, "printall-" + p.map(), priced(l.printAll(), p.printAllCost()), "primary");
        button(b, "print-" + p.map(), priced(l.print(), p.printCost()), p.tiles().size() > 1 ? "" : "primary");
        if (o.postcards()) button(b, "postcard-" + p.map(), l.postcard(), "");
        if (o.gallery() && !p.shown()) button(b, "publish-" + p.map(), l.publish(), "");
        b.append("</div>");
    }

    private static String priced(String label, String cost) { return cost == null || cost.isBlank() ? label : label + " · " + cost; }

    private static void button(StringBuilder b, String id, String label, String cls) {
        b.append("<button id=\"").append(id).append('"');
        if (!cls.isEmpty()) b.append(" class=\"").append(cls).append('"');
        b.append('>').append(escape(label)).append("</button>");
    }

    /** What a clicked element id means, or null for anything the album does not know. Internal, not API. */
    public static Click click(String id) {
        if (id == null) return null;
        if (id.equals("search") || id.equals("classic") || id.equals("cancel")) return new Click(id, -1);
        int dash = id.lastIndexOf('-');
        if (dash <= 0) return null;
        String action = switch (id.substring(0, dash)) {
            case "print" -> "print"; case "printall" -> "print-all"; case "postcard" -> "postcard"; case "publish" -> "publish"; case "page" -> "page"; case "confirmall" -> "confirm-all";
            default -> null;
        };
        if (action == null) return null;
        try { return new Click(action, Integer.parseInt(id.substring(dash + 1))); }
        catch (NumberFormatException invalid) { return null; }
    }

    /** Escapes text for HTML element content and quoted attributes. Internal, not API. */
    public static String escape(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;"); case '<' -> out.append("&lt;"); case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;"); case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** The page's look: dark like Vystorm's screens, three cards across. Internal, not API. */
    public static final String CSS = """
            html, body { background: #15171c; color: #e8e6e3; font-family: sans-serif; font-size: 13px; margin: 0; }
            body { padding: 10px; }
            .head { margin-bottom: 6px; }
            .title { font-size: 18px; font-weight: bold; color: #f2c14e; }
            .muted { color: #9a9a9a; }
            .search { margin-bottom: 8px; }
            .search input { background: #23262e; color: #e8e6e3; border: 1px solid #3a3f4b; padding: 3px 6px; width: 220px; }
            table.grid { border-collapse: separate; border-spacing: 8px; width: 100%; }
            td.card { background: #1f2229; border: 1px solid #343a46; border-radius: 6px; padding: 8px; vertical-align: top; width: 33%; text-align: center; }
            table.picture { border-collapse: collapse; margin: 0 auto 4px auto; }
            table.picture td { padding: 0; }
            .date { color: #9a9a9a; font-size: 11px; }
            .caption { font-style: italic; margin: 2px 0; }
            .buttons { margin-top: 4px; }
            button { background: #2d3240; color: #e8e6e3; border: 1px solid #4a5163; border-radius: 4px; padding: 3px 7px; margin: 2px; font-size: 12px; }
            button.primary { background: #3d6b3f; border-color: #5a9a5c; }
            button.quiet { background: transparent; border-color: #3a3f4b; color: #b8b8b8; font-size: 11px; }
            .confirm { color: #f2c14e; margin: 2px 0; }
            .pages { text-align: center; margin-top: 6px; }
            """;
}
