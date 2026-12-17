package at.esoren.vystormsnapshot.camera.internal;

import java.util.List;
import java.util.Locale;
import org.bukkit.Material;

/**
 * Photo quality (1.23.0). A map has a fixed 128×128 pixels, so a finer photo cannot have more pixels: it looks at each
 * pixel more closely instead. {@link #NORMAL} casts one ray through the middle of every map pixel and matches the colour
 * to the map palette, exactly like 1.22.0. The finer levels trace two points inside every pixel, look up to
 * {@code samples}×{@code samples} times inside a pixel where those two disagree (edges, leaves, thin things),
 * average in linear light, filter block textures by distance and dither the result into the map palette.
 * Any thread. Internal, not API.
 */
public enum Quality {
    NORMAL("normal", 1, Material.PAPER),
    FINE("fine", 2, Material.MAP),
    FINER("finer", 3, Material.ITEM_FRAME),
    FINEST("finest", 4, Material.GLOW_ITEM_FRAME);

    /** Internal, not API. */
    public final String id;
    /** Rays per axis inside a pixel that needs a closer look (so up to samples² per pixel). Internal, not API. */
    public final int samples;
    /** Internal, not API. */
    public final Material icon;

    Quality(String id, int samples, Material icon) {
        this.id = id;
        this.samples = samples;
        this.icon = icon;
    }

    /** Internal, not API. */
    public static Quality parse(String text) {
        if (text == null) return null;
        String wanted = text.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (Quality quality : values()) if (quality.id.equals(wanted)) return quality;
        return null;
    }

    /**
     * The quality a photo of {@code pixels} map pixels really gets: lowered step by step while its worst case
     * (pixels × samples²) exceeds {@code maxSamples}, so very big photos stay affordable. Never below {@link #NORMAL}.
     * Internal, not API.
     */
    public static Quality fitting(Quality wanted, long pixels, long maxSamples) {
        Quality q = wanted == null ? NORMAL : wanted;
        while (q != NORMAL && pixels * q.samples * q.samples > maxSamples) q = values()[q.ordinal() - 1];
        return q;
    }

    /** Config list → qualities in the given order, unknown names and duplicates dropped; never empty. Internal, not API. */
    public static List<Quality> list(List<String> names) {
        java.util.LinkedHashSet<Quality> set = new java.util.LinkedHashSet<>();
        if (names != null) for (String name : names) {
            Quality q = parse(name);
            if (q != null) set.add(q);
        }
        if (set.isEmpty()) set.add(NORMAL);
        return List.copyOf(set);
    }
}
