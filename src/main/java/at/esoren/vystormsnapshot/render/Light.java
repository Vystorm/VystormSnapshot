package at.esoren.vystormsnapshot.render;

/**
 * sRGB ↔ linear light. Averaging colours (several rays per map pixel, texture mip levels) is done in linear light so a
 * black/white edge becomes the grey the eye expects instead of a too dark one. Pure, table-driven.
 * Any thread. Internal, not API.
 */
public final class Light {
    private Light() {}

    private static final double[] LINEAR = new double[256];
    /** Linear value → sRGB byte, 4096 steps (finer than a byte in the dark part where sRGB is steep). */
    private static final int[] SRGB = new int[4097];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            LINEAR[i] = c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
        for (int i = 0; i <= 4096; i++) {
            double l = i / 4096.0;
            double c = l <= 0.0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
            SRGB[i] = (int) Math.round(Math.clamp(c, 0, 1) * 255);
        }
    }

    /** sRGB channel 0..255 → linear 0..1. Internal, not API. */
    public static double linear(int channel) { return LINEAR[channel & 255]; }

    /** Linear 0..1 → sRGB channel 0..255 (clamped). Internal, not API. */
    public static int srgb(double linear) {
        if (!(linear > 0)) return 0;
        if (linear >= 1) return 255;
        // interpolate between the two table steps so averages do not band
        double at = linear * 4096;
        int i = (int) at;
        double t = at - i;
        return (int) Math.round(SRGB[i] + (SRGB[i + 1] - SRGB[i]) * t);
    }

    /** Average of packed 0xRRGGBB colours in linear light. Internal, not API. */
    public static int average(int[] rgb, int count) {
        if (count <= 0) return 0;
        double r = 0, g = 0, b = 0;
        for (int i = 0; i < count; i++) {
            r += LINEAR[rgb[i] >> 16 & 255];
            g += LINEAR[rgb[i] >> 8 & 255];
            b += LINEAR[rgb[i] & 255];
        }
        return srgb(r / count) << 16 | srgb(g / count) << 8 | srgb(b / count);
    }
}
