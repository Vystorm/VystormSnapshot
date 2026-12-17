package at.esoren.vystormsnapshot.render.internal;

import static at.esoren.vystormsnapshot.render.internal.TexturePainter.SIZE;

/** Seeded hash noise and colour arithmetic for the generated block textures. Pure. Any thread. Internal, not API. */
final class TextureMath {
    private TextureMath() {}

    /** Integer hash noise in [0, 1). */
    static double hash01(int seed, int x, int y) {
        int h = seed ^ (x * 0x27d4eb2d) ^ (y * 0x165667b1);
        h ^= h >>> 15;
        h *= 0x2c1b3c6d;
        h ^= h >>> 12;
        h *= 0x297a2d39;
        h ^= h >>> 15;
        return (h >>> 8) / (double) (1 << 24);
    }

    /** Per-texel noise in [-1, 1). */
    static double noise(int seed, int x, int y) { return hash01(seed, x & 15, y & 15) * 2 - 1; }

    /** Smooth value noise with cells {@code cell} texels wide that wraps at 16 texels, in [-1, 1]. */
    static double smooth(int seed, int x, int y, int cell) {
        int cells = SIZE / cell;
        double fx = (double) x / cell, fy = (double) y / cell;
        int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
        double tx = fade(fx - x0), ty = fade(fy - y0);
        double a = hash01(seed + 7, Math.floorMod(x0, cells), Math.floorMod(y0, cells));
        double b = hash01(seed + 7, Math.floorMod(x0 + 1, cells), Math.floorMod(y0, cells));
        double c = hash01(seed + 7, Math.floorMod(x0, cells), Math.floorMod(y0 + 1, cells));
        double d = hash01(seed + 7, Math.floorMod(x0 + 1, cells), Math.floorMod(y0 + 1, cells));
        double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
        return (top + (bottom - top) * ty) * 2 - 1;
    }

    private static double fade(double t) { return t * t * (3 - 2 * t); }

    /** {@code rgb} with every channel times {@code factor}, clamped. */
    static int shade(int rgb, double factor) {
        int r = (int) Math.clamp(Math.round((rgb >> 16 & 255) * factor), 0, 255);
        int g = (int) Math.clamp(Math.round((rgb >> 8 & 255) * factor), 0, 255);
        int b = (int) Math.clamp(Math.round((rgb & 255) * factor), 0, 255);
        return r << 16 | g << 8 | b;
    }

    /** {@code a} towards {@code b} by {@code t}. */
    static int mix(int a, int b, double t) {
        int r = (int) Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int g = (int) Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }
}
