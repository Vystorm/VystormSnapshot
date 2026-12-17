package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Optics;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * A mob without a model (or without its texture) in a photo (1.26.0): a soft cloud of loose pixels in the mob's colours,
 * like particles, instead of a solid block. The cloud fills the mob's box as an egg shape whose particles thin out towards
 * the edge, so what is behind it shows through. Which cells hold a particle depends only on the mob's id and the cell, so
 * a mob looks the same in every photo and the cloud moves with it.
 *
 * <p>A ray walks the cells of the box (a dozen at most for a mob of normal size) and stops at the first particle.
 * Server thread only.
 */
final class EffectCloud implements Figure {
    /** Share of the cells in the middle of the cloud that hold a particle; it falls to none at the edge. */
    static final double CORE = 0.6;
    /** Cells along the largest side of the box, at least this many across its narrowest side, and the cell size limits in blocks. */
    static final int CELLS = 14, ACROSS = 5;
    /** How far the cloud reaches out of the box, as a share of its size: a soft edge around the mob. */
    static final double SPREAD = 0.25;
    static final double MIN_CELL = 1 / 16.0, MAX_CELL = 0.25;

    private final double[] min = new double[3], max = new double[3], center = new double[3], half = new double[3];
    private final double cell;
    private final int seed;
    private final int[] palette;

    EffectCloud(BoundingBox box, int color, int id) {
        min[0] = box.getMinX(); min[1] = box.getMinY(); min[2] = box.getMinZ();
        max[0] = box.getMaxX(); max[1] = box.getMaxY(); max[2] = box.getMaxZ();
        double largest = 0, narrowest = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            double grow = (max[i] - min[i]) * (i == 1 ? SPREAD / 2 : SPREAD);
            if (i != 1) min[i] -= grow; // not into the ground
            max[i] += grow;
            narrowest = Math.min(narrowest, max[i] - min[i]);
            center[i] = (min[i] + max[i]) / 2;
            half[i] = Math.max(1e-3, (max[i] - min[i]) / 2);
            largest = Math.max(largest, max[i] - min[i]);
        }
        cell = Math.clamp(Math.min(largest / CELLS, narrowest / ACROSS), MIN_CELL, MAX_CELL);
        seed = mix(id * 0x9E3779B9 + 0x632BE5AB);
        palette = palette(color);
    }

    /** Four shades of the mob's colour: darker, the colour, lighter and a pale glint. */
    static int[] palette(int color) {
        return new int[]{scale(color, 0.72), color & 0xFFFFFF, scale(color, 1.18), Optics.blend(color & 0xFFFFFF, 0xFFFFFF, 0.35)};
    }

    private static int scale(int rgb, double f) {
        int r = (int) Math.min(255, (rgb >> 16 & 255) * f), g = (int) Math.min(255, (rgb >> 8 & 255) * f), b = (int) Math.min(255, (rgb & 255) * f);
        return r << 16 | g << 8 | b;
    }

    @Override
    public PlayerFigure.Hit hit(Vector origin, Vector direction, double limit) {
        double[] o = {origin.getX(), origin.getY(), origin.getZ()}, d = {direction.getX(), direction.getY(), direction.getZ()};
        // slab test against the box; 'axis' is the side the ray enters through
        double near = 0, far = limit;
        int axis = -1;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-12) {
                if (o[i] < min[i] || o[i] > max[i]) return null;
                continue;
            }
            double t1 = (min[i] - o[i]) / d[i], t2 = (max[i] - o[i]) / d[i];
            if (t1 > t2) { double s = t1; t1 = t2; t2 = s; }
            if (t1 > near) { near = t1; axis = i; }
            far = Math.min(far, t2);
            if (near > far) return null;
        }
        // walk the cells (grid from the box corner, so the pattern moves with the mob)
        int[] c = new int[3], step = new int[3], last = new int[3];
        double[] next = new double[3], delta = new double[3];
        for (int i = 0; i < 3; i++) {
            double p = o[i] + d[i] * (near + 1e-9) - min[i];
            last[i] = Math.max(0, (int) Math.ceil((max[i] - min[i]) / cell) - 1);
            c[i] = Math.clamp((int) Math.floor(p / cell), 0, last[i]);
            if (d[i] > 0) { step[i] = 1; next[i] = near + ((c[i] + 1) * cell - p) / d[i]; delta[i] = cell / d[i]; }
            else if (d[i] < 0) { step[i] = -1; next[i] = near + (c[i] * cell - p) / d[i]; delta[i] = -cell / d[i]; }
            else { step[i] = 0; next[i] = Double.MAX_VALUE; delta[i] = Double.MAX_VALUE; }
        }
        double t = near;
        for (int guard = 0; guard < 96 && t <= far; guard++) {
            int h = cellHash(c[0], c[1], c[2]);
            if (occupied(c, h)) {
                if (axis < 0) axis = 1;
                BlockFace face = switch (axis) {
                    case 0 -> d[0] > 0 ? BlockFace.WEST : BlockFace.EAST;
                    case 1 -> d[1] > 0 ? BlockFace.DOWN : BlockFace.UP;
                    default -> d[2] > 0 ? BlockFace.NORTH : BlockFace.SOUTH;
                };
                return new PlayerFigure.Hit(Math.max(t, 1e-6), palette[(h >>> 20) & 3], face);
            }
            int a = next[0] < next[1] ? (next[0] < next[2] ? 0 : 2) : (next[1] < next[2] ? 1 : 2);
            t = next[a];
            next[a] += delta[a];
            c[a] += step[a];
            axis = a;
            if (c[a] < 0 || c[a] > last[a]) return null;
        }
        return null;
    }

    /** Whether the cell holds a particle: likely in the middle of the egg shape, never outside it. */
    private boolean occupied(int[] c, int hash) {
        double r = 0;
        for (int i = 0; i < 3; i++) {
            double q = (min[i] + (c[i] + 0.5) * cell - center[i]) / (half[i] + cell * 0.5);
            r += q * q;
        }
        if (r >= 1) return false;
        double density = CORE * (1 - r);
        return (hash & 0xFFFF) < density * 65536;
    }

    private int cellHash(int x, int y, int z) {
        return mix(seed ^ x * 0x27D4EB2D ^ y * 0x165667B1 ^ z * 0x61C88647);
    }

    static int mix(int h) {
        h ^= h >>> 16;
        h *= 0x85EBCA6B;
        h ^= h >>> 13;
        h *= 0xC2B2AE35;
        h ^= h >>> 16;
        return h;
    }
}
