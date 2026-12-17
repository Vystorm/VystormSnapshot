package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Optics;

import java.util.List;
import org.bukkit.block.BlockFace;
import org.bukkit.util.Vector;

/**
 * A mob in a photo as its box model with its textures (1.26.0), captured at shutter time like {@link PlayerFigure}: the
 * position, the turn and the textures are fixed then; rendering reads no live entity. Faces are two-sided and a texel
 * that is (almost) transparent lets the ray through, so outer layers (hats, jackets, wool) show what is under them.
 * Server thread only.
 */
final class MobFigure implements Figure {
    /** Texels below this alpha are see-through, as the game's cut-out entity rendering. */
    static final int CUTOUT = 26;

    /**
     * One mesh with the textures painted on it, bottom first. {@code tints} multiply each texture (0xFFFFFF: none), as
     * the wool colour of a sheep.
     * Server thread only.
     */
    record Layer(MobModels.Mesh mesh, SurfaceTexture[] textures, int[] tints) {}

    private final List<Layer> layers;
    private final double fx, fy, fz, cos, sin, scale;
    private final double[] min = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, max = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};

    MobFigure(List<Layer> layers, Vector feet, double yaw, double scale) {
        this.layers = List.copyOf(layers);
        fx = feet.getX();
        fy = feet.getY();
        fz = feet.getZ();
        cos = Math.cos(Math.toRadians(yaw));
        sin = Math.sin(Math.toRadians(yaw));
        this.scale = scale <= 0 ? 1 : scale;
        for (Layer layer : this.layers) for (int i = 0; i < 3; i++) {
            min[i] = Math.min(min[i], layer.mesh.min()[i]);
            max[i] = Math.max(max[i], layer.mesh.max()[i]);
        }
    }

    @Override
    public PlayerFigure.Hit hit(Vector origin, Vector direction, double limit) {
        // the ray in model space; dividing both by the scale keeps t the distance along the world ray
        double vx = origin.getX() - fx, vy = origin.getY() - fy, vz = origin.getZ() - fz;
        double ox = (cos * vx + sin * vz) / scale, oy = vy / scale, oz = (-sin * vx + cos * vz) / scale;
        double dx = (cos * direction.getX() + sin * direction.getZ()) / scale, dy = direction.getY() / scale,
                dz = (-sin * direction.getX() + cos * direction.getZ()) / scale;
        if (!box(ox, oy, oz, dx, dy, dz, min, max, limit)) return null;
        double best = limit;
        int color = 0;
        double nx = 0, ny = 0, nz = 0;
        boolean found = false;
        for (int l = 0; l < layers.size(); l++) {
            Layer layer = layers.get(l);
            MobModels.Mesh mesh = layer.mesh;
            // a later layer on the same faces (the wool of a lamb) wins the tie: the game draws it over the first
            double tie = l == 0 ? 0 : 1e-4;
            if (layers.size() > 1 && !box(ox, oy, oz, dx, dy, dz, mesh.min(), mesh.max(), best + tie)) continue;
            double[] f = mesh.faces();
            for (int o = 0; o < f.length; o += MobModels.STRIDE) {
                double dn = dx * f[o + 3] + dy * f[o + 4] + dz * f[o + 5];
                if (Math.abs(dn) < 1e-12) continue;
                double t = ((f[o] - ox) * f[o + 3] + (f[o + 1] - oy) * f[o + 4] + (f[o + 2] - oz) * f[o + 5]) / dn;
                if (t <= 1e-6 || t >= best + tie) continue;
                double qx = ox + t * dx - f[o], qy = oy + t * dy - f[o + 1], qz = oz + t * dz - f[o + 2];
                double a = qx * f[o + 6] + qy * f[o + 7] + qz * f[o + 8];
                if (a < -1e-6 || a > 1 + 1e-6) continue;
                double b = qx * f[o + 9] + qy * f[o + 10] + qz * f[o + 11];
                if (b < -1e-6 || b > 1 + 1e-6) continue;
                double u = f[o + 12] + a * f[o + 14] + b * f[o + 16], v = f[o + 13] + a * f[o + 15] + b * f[o + 17];
                int argb = paint(layer, u, v);
                if ((argb >>> 24) < CUTOUT || !solid(layer, u, v, argb >>> 24)) continue;
                best = t;
                color = argb & 0xffffff;
                nx = f[o + 3];
                ny = f[o + 4];
                nz = f[o + 5];
                found = true;
            }
        }
        if (!found) return null;
        // the face as the camera sees it: its normal back in the world, turned towards the camera
        double wx = cos * nx - sin * nz, wz = sin * nx + cos * nz, wy = ny;
        if (wx * direction.getX() + wy * direction.getY() + wz * direction.getZ() > 0) {
            wx = -wx;
            wy = -wy;
            wz = -wz;
        }
        return new PlayerFigure.Hit(best, color, side(wx, wy, wz));
    }

    /** Texels at least this opaque are solid; below, a fixed texel pattern lets that share of rays through (slime jelly). */
    static final int SOLID = 230;

    /**
     * Whether a half see-through texel stops the ray: a fixed pattern per texel, so a photo shows what is behind the jelly of
     * a slime through every other texel, the same in every photo.
     */
    static boolean solid(Layer layer, double u, double v, int alpha) {
        if (alpha >= SOLID) return true;
        SurfaceTexture base = layer.textures[0];
        int w = base == null ? 64 : base.width, h = base == null ? 64 : base.height;
        int x = (int) (Math.clamp(u, 0, 0.999999) * w), y = (int) (Math.clamp(v, 0, 0.999999) * h);
        int mix = (x * 0x9E3779B1) ^ (y * 0x85EBCA6B);
        mix ^= mix >>> 15;
        mix *= 0x2C1B3C6D;
        mix ^= mix >>> 12;
        return (mix & 255) < alpha;
    }

    /** Shading side of a world normal: the axis it points along most. */
    static BlockFace side(double x, double y, double z) {
        double ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        if (ay >= ax && ay >= az) return y >= 0 ? BlockFace.UP : BlockFace.DOWN;
        if (ax >= az) return x >= 0 ? BlockFace.EAST : BlockFace.WEST;
        return z >= 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** The layer's textures at (u, v) laid over each other; alpha is the most opaque of them. */
    static int paint(Layer layer, double u, double v) {
        int rgb = 0, alpha = 0;
        for (int i = 0; i < layer.textures.length; i++) {
            SurfaceTexture texture = layer.textures[i];
            if (texture == null) continue;
            int x = (int) (Math.clamp(u, 0, 0.999999) * texture.width), y = (int) (Math.clamp(v, 0, 0.999999) * texture.height);
            int argb = texture.pixel(x, y);
            int a = argb >>> 24;
            if (a < CUTOUT) continue;
            int tint = layer.tints[i];
            if (tint != 0xFFFFFF) argb = SurfaceTexture.composite(argb | 0xFF000000, 0, tint, true);
            rgb = alpha == 0 ? argb & 0xffffff : Optics.blend(rgb, argb & 0xffffff, a / 255.0);
            alpha = Math.max(alpha, a);
        }
        return alpha << 24 | rgb;
    }

    /** Slab test of the ray against a box in model space, closer than {@code limit}. */
    private static boolean box(double ox, double oy, double oz, double dx, double dy, double dz, double[] min, double[] max, double limit) {
        double near = 0, far = limit;
        double[] o = {ox, oy, oz}, d = {dx, dy, dz};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-12) {
                if (o[i] < min[i] || o[i] > max[i]) return false;
                continue;
            }
            double t1 = (min[i] - o[i]) / d[i], t2 = (max[i] - o[i]) / d[i];
            if (t1 > t2) { double s = t1; t1 = t2; t2 = s; }
            near = Math.max(near, t1);
            far = Math.min(far, t2);
            if (near > far) return false;
        }
        return true;
    }
}
