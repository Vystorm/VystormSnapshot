package at.esoren.vystormsnapshot.render;

/**
 * Floyd–Steinberg error diffusion into the map palette, pixel by pixel in reading order (so a photo can be developed a
 * few pixels per tick). The map palette has no colour between some neighbouring shades; spreading the rounding error to
 * the next pixels turns a soft gradient into a fine pattern instead of hard bands. Runs over the whole
 * picture, so the pattern continues across the maps of a big photo.
 * Any thread. Internal, not API.
 */
public final class Dither {
    /** Accumulated error is capped so a colour the palette cannot show does not smear across the picture. */
    static final int MAX_ERROR = 48;
    /**
     * A pixel passes on at most this much of its own rounding error per channel. Gentle on purpose: where the palette
     * has no colour near the wanted one (a pale sky lies between blue, lavender and white) full error diffusion paints a
     * coarse speckle; this keeps such areas calm and still smooths gradients the palette can follow.
     */
    static final int OWN_ERROR = 10;
    /**
     * Error is passed on only where the picture itself has detail: up to {@code CALM} (largest channel difference to the
     * already developed neighbours left, up-left, up and up-right) nothing, from {@code ACTIVE} on the full share, linear
     * in between. A smooth sky the palette cannot follow then gets clean colour steps instead of coloured speckles, while
     * textures and edges keep their dithered detail. Looks only at pixels already developed, so it costs O(1) per pixel.
     * Internal, not API.
     */
    public static final int CALM = 4, ACTIVE = 16;
    private static final int NONE = -1;
    private final int width;
    private float[] current, next;
    private int[] above, row;

    /** Internal, not API. */
    public Dither(int width) {
        this.width = width;
        current = new float[(width + 2) * 3];
        next = new float[(width + 2) * 3];
        above = new int[width];
        row = new int[width];
        java.util.Arrays.fill(above, NONE);
        java.util.Arrays.fill(row, NONE);
    }

    /** The palette index for pixel {@code x} of the current row; call {@link #nextRow()} after the last pixel of a row. Internal, not API. */
    public byte pixel(int x, int rgb, Palette palette) {
        int at = (x + 1) * 3;
        int input = rgb & 0xFFFFFF;
        float share = share(activity(x, input));
        row[x] = input;
        // A calm pixel also takes in only its share of the error from its neighbours: otherwise the error an edge passes
        // on lands in the smooth area next to it (water below the horizon, the sky beside a tree) as stray dots and
        // a second, shifted line along the edge.
        float r = clampError(current[at]) * share + (rgb >> 16 & 255);
        float g = clampError(current[at + 1]) * share + (rgb >> 8 & 255);
        float b = clampError(current[at + 2]) * share + (rgb & 255);
        int wr = Math.round(Math.clamp(r, 0, 255)), wg = Math.round(Math.clamp(g, 0, 255)), wb = Math.round(Math.clamp(b, 0, 255));
        byte index = palette.matchFine(wr, wg, wb);
        int shown = palette.shown(index);
        if (share > 0) spread(x, own(r - (shown >> 16 & 255)) * share, own(g - (shown >> 8 & 255)) * share, own(b - (shown & 255)) * share);
        return index;
    }

    /** A pixel that is not dithered (a frame): it passes no error on. Internal, not API. */
    public void skip(int x) {
        int at = (x + 1) * 3;
        current[at] = current[at + 1] = current[at + 2] = 0;
        row[x] = NONE;
    }

    /** Internal, not API. */
    public void nextRow() {
        float[] done = current;
        current = next;
        next = done;
        java.util.Arrays.fill(next, 0);
        int[] seen = above;
        above = row;
        row = seen;
        java.util.Arrays.fill(row, NONE);
    }

    /** Largest channel difference of the input to the neighbours already developed (frames and borders count as none). */
    private int activity(int x, int input) {
        int most = difference(input, above[x]);
        if (x > 0) most = Math.max(most, Math.max(difference(input, row[x - 1]), difference(input, above[x - 1])));
        if (x + 1 < width) most = Math.max(most, difference(input, above[x + 1]));
        return most;
    }

    private static int difference(int a, int b) {
        if (b == NONE) return 0;
        return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)), Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255))));
    }

    /** The share of the error a pixel passes on for its activity. Internal, not API. */
    public static float share(int activity) {
        if (activity <= CALM) return 0;
        if (activity >= ACTIVE) return 1;
        return (activity - CALM) / (float) (ACTIVE - CALM);
    }

    private void spread(int x, float er, float eg, float eb) {
        float[] e = {er, eg, eb};
        for (int c = 0; c < 3; c++) {
            if (x + 1 < width) current[(x + 2) * 3 + c] += e[c] * 7 / 16f;
            if (x > 0) next[x * 3 + c] += e[c] * 3 / 16f;
            next[(x + 1) * 3 + c] += e[c] * 5 / 16f;
            if (x + 1 < width) next[(x + 2) * 3 + c] += e[c] / 16f;
        }
    }

    private static float own(float e) { return Math.clamp(e, -OWN_ERROR, OWN_ERROR); }

    private static float clampError(float e) { return Math.clamp(e, -MAX_ERROR, MAX_ERROR); }
}
