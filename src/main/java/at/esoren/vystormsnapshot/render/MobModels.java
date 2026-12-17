package at.esoren.vystormsnapshot.render;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The box models of the mobs photos draw as models (1.26.0), read once from {@code mob-models.txt} in the jar: plain
 * numbers (corners and texture corners of every face) written by {@code tools/MobModelDump.java} from the model code of
 * the Minecraft client. The file holds no textures; those come from the server's textures.zip.
 *
 * <p>Model space: blocks, feet at y 0, the mob looking towards +z.
 * Any thread. Internal, not API.
 */
public final class MobModels {
    /** Doubles per face in {@link Mesh#faces}. */
    static final int STRIDE = 18;

    /**
     * Faces ready for ray tests. Per face: corner p0 (0-2), normal n = e1 x e2 (3-5), the vectors that turn a point on
     * the face into its two edge coordinates (6-8, 9-11), texture corner (12-13) and the texture steps along both
     * edges (14-15, 16-17). {@code min}/{@code max} bound all faces.
     * Any thread.
     */
    record Mesh(double[] faces, double[] min, double[] max) {
        int count() { return faces.length / STRIDE; }
    }

    private static volatile Map<String, Mesh> all;

    private MobModels() {}

    /** Every model by its id ("cow", "sheep_wool", "villager_baby" ...); empty when the file is missing or broken. Internal, not API. */
    public static Map<String, Mesh> all() {
        Map<String, Mesh> loaded = all;
        if (loaded == null) {
            synchronized (MobModels.class) {
                loaded = all;
                if (loaded == null) {
                    try (InputStream in = MobModels.class.getResourceAsStream("/mob-models.txt")) {
                        loaded = in == null ? Map.of() : parse(new InputStreamReader(in, StandardCharsets.UTF_8));
                    } catch (IOException | RuntimeException broken) {
                        loaded = Map.of();
                    }
                    all = loaded;
                }
            }
        }
        return loaded;
    }

    static Mesh get(String id) { return all().get(id); }

    static Map<String, Mesh> parse(Reader source) throws IOException {
        Map<String, Mesh> models = new HashMap<>();
        BufferedReader reader = new BufferedReader(source);
        String id = null;
        double[] faces = null, min = null, max = null;
        int count = 0;
        for (String line; (line = reader.readLine()) != null; ) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split(" ");
            if (parts[0].equals("model")) {
                if (id != null) models.put(id, mesh(faces, count, min, max));
                id = parts[1];
                min = new double[]{Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
                max = new double[]{-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
                faces = new double[Integer.parseInt(parts[2]) * STRIDE];
                count = 0;
            } else if (parts[0].equals("quad") && faces != null && parts.length == 21) {
                double[] v = new double[20];
                for (int i = 0; i < 20; i++) v[i] = Double.parseDouble(parts[i + 1]);
                if (!face(v, faces, count * STRIDE)) continue;
                count++;
                for (int corner = 0; corner < 4; corner++) for (int axis = 0; axis < 3; axis++) {
                    min[axis] = Math.min(min[axis], v[corner * 5 + axis] - 0.001);
                    max[axis] = Math.max(max[axis], v[corner * 5 + axis] + 0.001);
                }
            }
        }
        if (id != null) models.put(id, mesh(faces, count, min, max));
        return Map.copyOf(models);
    }

    private static Mesh mesh(double[] faces, int count, double[] min, double[] max) {
        return new Mesh(java.util.Arrays.copyOf(faces, count * STRIDE), min, max);
    }

    /** One face from four corners (x y z u v each); false for a face without area. */
    private static boolean face(double[] v, double[] out, int o) {
        double[] p0 = {v[0], v[1], v[2]}, p1 = {v[5], v[6], v[7]}, p3 = {v[15], v[16], v[17]};
        double[] e1 = sub(p1, p0), e2 = sub(p3, p0), n = cross(e1, e2);
        double nn = dot(n, n);
        if (nn < 1e-14) return false;
        double[] va = cross(e2, n), vb = cross(n, e1);
        for (int i = 0; i < 3; i++) {
            out[o + i] = p0[i];
            out[o + 3 + i] = n[i];
            out[o + 6 + i] = va[i] / nn;
            out[o + 9 + i] = vb[i] / nn;
        }
        out[o + 12] = v[3];
        out[o + 13] = v[4];
        out[o + 14] = v[8] - v[3];
        out[o + 15] = v[9] - v[4];
        out[o + 16] = v[18] - v[3];
        out[o + 17] = v[19] - v[4];
        return true;
    }

    static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
}
