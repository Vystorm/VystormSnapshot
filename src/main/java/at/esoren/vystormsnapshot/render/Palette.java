package at.esoren.vystormsnapshot.render;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import org.bukkit.map.MapPalette;

/**
 * RGB → map colour index, cached (matching against the palette is the slow part of rendering). {@link #match} is the
 * 1.22.0 lookup (5 bits per channel); {@link #matchFine} looks up 6 bits per channel and is used with dithering, which
 * also needs the colour each index really shows ({@link #shown}).
 * Server thread only. Internal, not API.
 */
public final class Palette {
    private final Map<Integer, Byte> cache = new HashMap<>();
    private final IntUnaryOperator matcher;
    private final IntUnaryOperator colours;
    /** 64×64×64 lookup, -1 = not yet matched (0..255 = index as unsigned byte). */
    private short[] fine;
    private final int[] shown = new int[256];
    private final boolean[] known = new boolean[256];

    /** Internal, not API. */
    public Palette() {
        this(Palette::bukkitMatch, index -> color((byte) index).getRGB() & 0xFFFFFF);
    }

    /** For tests: {@code matcher} maps 0xRRGGBB to an index (0..255), {@code colours} an index to 0xRRGGBB. Internal, not API. */
    public Palette(IntUnaryOperator matcher, IntUnaryOperator colours) {
        this.matcher = matcher;
        this.colours = colours;
    }

    /** Internal, not API. */
    public byte match(int rgb) {
        rgb = (rgb & 0xF8F8F8) | 0x040404;
        Byte known = cache.get(rgb);
        if (known != null) return known;
        byte index = (byte) matcher.applyAsInt(rgb);
        if (cache.size() < 65_536) cache.put(rgb, index);
        return index;
    }

    /** Nearest map colour with 6 bits per channel. Internal, not API. */
    public byte matchFine(int r, int g, int b) {
        if (fine == null) {
            fine = new short[1 << 18];
            java.util.Arrays.fill(fine, (short) -1);
        }
        int key = (Math.clamp(r, 0, 255) >> 2) << 12 | (Math.clamp(g, 0, 255) >> 2) << 6 | (Math.clamp(b, 0, 255) >> 2);
        short at = fine[key];
        if (at < 0) {
            int rgb = ((key >> 12) << 2 | 2) << 16 | (((key >> 6) & 63) << 2 | 2) << 8 | ((key & 63) << 2 | 2);
            at = (short) (matcher.applyAsInt(rgb) & 0xFF);
            fine[key] = at;
        }
        return (byte) at;
    }

    /** The colour a map shows for {@code index}. Internal, not API. */
    public int shown(byte index) {
        int i = index & 0xFF;
        if (!known[i]) {
            shown[i] = colours.applyAsInt(i);
            known[i] = true;
        }
        return shown[i];
    }

    @SuppressWarnings({"deprecation", "removal"})
    private static int bukkitMatch(int rgb) {
        return MapPalette.matchColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF) & 0xFF;
    }

    /** Internal, not API. */
    public @SuppressWarnings({"deprecation", "removal"})
    static java.awt.Color color(byte index) { return MapPalette.getColor(index); }
}
