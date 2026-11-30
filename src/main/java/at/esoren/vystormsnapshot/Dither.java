package at.esoren.vystormsnapshot;

/**
 * Floyd–Steinberg error diffusion into the map palette, pixel by pixel in reading order (so a photo can be developed a
 * few pixels per tick). The map palette has no colour between some neighbouring shades; spreading the rounding error to
 * the next pixels turns a soft gradient into a fine pattern instead of hard bands. Runs over the whole
 * picture, so the pattern continues across the maps of a big photo.
 */
final class Dither {
    /** Accumulated error is capped so a colour the palette cannot show does not smear across the picture. */
    static final int MAX_ERROR = 48;
    /**
     * A pixel passes on at most this much of its own rounding error per channel. Gentle on purpose: where the palette
     * has no colour near the wanted one (a pale sky lies between blue, lavender and white) full error diffusion paints a
     * coarse speckle; this keeps such areas calm and still smooths gradients the palette can follow.
     */
    static final int OWN_ERROR = 10;
    private final int width;
    private float[] current, next;

    Dither(int width) {
        this.width = width;
        current = new float[(width + 2) * 3];
        next = new float[(width + 2) * 3];
    }

    /** The palette index for pixel {@code x} of the current row; call {@link #nextRow()} after the last pixel of a row. */
    byte pixel(int x, int rgb, Palette palette) {
        int at = (x + 1) * 3;
        float r = clampError(current[at]) + (rgb >> 16 & 255);
        float g = clampError(current[at + 1]) + (rgb >> 8 & 255);
        float b = clampError(current[at + 2]) + (rgb & 255);
        int wr = Math.round(Math.clamp(r, 0, 255)), wg = Math.round(Math.clamp(g, 0, 255)), wb = Math.round(Math.clamp(b, 0, 255));
        byte index = palette.matchFine(wr, wg, wb);
        int shown = palette.shown(index);
        spread(x, own(r - (shown >> 16 & 255)), own(g - (shown >> 8 & 255)), own(b - (shown & 255)));
        return index;
    }

    /** A pixel that is not dithered (a frame): it passes no error on. */
    void skip(int x) {
        int at = (x + 1) * 3;
        current[at] = current[at + 1] = current[at + 2] = 0;
    }

    void nextRow() {
        float[] done = current;
        current = next;
        next = done;
        java.util.Arrays.fill(next, 0);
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
