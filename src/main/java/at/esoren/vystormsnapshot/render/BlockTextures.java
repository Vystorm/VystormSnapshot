package at.esoren.vystormsnapshot.render;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;

/**
 * Reads vanilla/resource-pack assets once; rendering never opens files or downloads textures. Since 1.23.0 a block's
 * model faces are prepared once per block state (texture, bounds, uv, rotation), so a ray that hits it no longer walks
 * the JSON; the colours are the same as before.
 * Any thread. Internal, not API.
 */
public final class BlockTextures {
    /** Internal, not API. */
    public static final BlockTextures EMPTY = new BlockTextures(Map.of(), Map.of(), Map.of(), Map.of(), null);
    /** Describes a block model and its texture references. Any thread. */
    private record Model(Map<String, String> textures, JsonArray elements) {}
    /** Selects a texture for the visible block face. Any thread. */
    private record Selection(Model model, int x, int y) {}
    private static final String[] SIDES = {"up", "down", "north", "south", "west", "east"};
    /** One element face, ready to sample. Any thread. */
    private record Face(double[] from, double[] to, SurfaceTexture image, double[] uv, int rotation, boolean tinted) {}
    /** A block state with its rotation and, per side (index into {@link #SIDES}), the faces in model order. Any thread. */
    private record Prepared(int x, int y, Face[][] faces) {}
    private static final Prepared NONE = new Prepared(0, 0, new Face[6][]);
    private final Map<String, SurfaceTexture> images;
    private final Map<String, JsonObject> models, states;
    private final Map<String, Prepared> resolved = new HashMap<>();
    /** Same as {@link #resolved}, keyed by the server's block data (no state string built per ray). */
    private final Map<BlockData, Prepared> byData = new HashMap<>();
    /** Snapshot's own textures for blocks the pack does not cover (1.25.0); null: map colours there. */
    private final GeneratedTextures generated;
    /** Mob textures (1.26.0), keyed by their path below textures/entity/ without ".png", e.g. "cow/cow_temperate". */
    private final Map<String, SurfaceTexture> entities;
    private BlockTextures(Map<String, SurfaceTexture> images, Map<String, SurfaceTexture> entities, Map<String, JsonObject> models, Map<String, JsonObject> states, GeneratedTextures generated) {
        this.entities = Map.copyOf(entities);
        this.generated = generated;
        this.images = Map.copyOf(images);
        this.models = Map.copyOf(models);
        this.states = Map.copyOf(states);
    }
    /** Internal, not API. */
    public int size() {
        return images.size();
    }
    /** Number of mob textures (1.26.0). Internal, not API. */
    public int entityCount() {
        return entities.size();
    }
    /** A mob texture by its path below textures/entity/ without ".png"; null when the zip lacks it. */
    SurfaceTexture entity(String key) {
        return entities.get(key);
    }
    /** These textures, with Snapshot's own generated textures for every block they do not cover (null: none). Internal, not API. */
    public BlockTextures withGenerated(GeneratedTextures own) {
        return new BlockTextures(images, entities, models, states, own);
    }
    /** These textures without the mob textures (rendering.mob-models off). Internal, not API. */
    public BlockTextures withoutEntities() {
        return new BlockTextures(images, Map.of(), models, states, generated);
    }
    /** Internal, not API. */
    public boolean generated() {
        return generated != null;
    }
    /** Internal, not API. */
    public static BlockTextures load(Path path) throws IOException {
        Map<String, SurfaceTexture> images = new HashMap<>(), entities = new HashMap<>();
        Map<String, JsonObject> models = new HashMap<>(), states = new HashMap<>();
        long decoded = 0, total = 0, mobPixels = 0;
        int entries = 0;
        try (ZipFile zip = new ZipFile(path.toFile())) {
            var all = zip.entries();
            while (all.hasMoreElements()) {
                var entry = all.nextElement();
                String name = entry.getName();
                if (!name.startsWith("assets/minecraft/") || entry.isDirectory()) continue;
                boolean png = name.startsWith("assets/minecraft/textures/block/") && name.endsWith(".png");
                boolean mob = name.startsWith(TextureJar.ENTITY) && MobLook.wantedEntityTexture(name.substring(TextureJar.ENTITY.length()));
                boolean model = name.startsWith("assets/minecraft/models/block/") && name.endsWith(".json");
                boolean state = name.startsWith("assets/minecraft/blockstates/") && name.endsWith(".json");
                if (!png && !mob && !model && !state) continue;
                if (++entries > 20000) throw new IOException("Too many texture assets");
                int cap = png || mob ? 2_097_152 : 262_144;
                byte[] bytes;
                try (var in = zip.getInputStream(entry)) {
                    bytes = in.readNBytes(cap + 1);
                }
                if (mob && bytes.length > cap) continue;
                total += bytes.length;
                if (bytes.length > cap || total > 64L * 1024 * 1024) throw new IOException("Texture pack exceeds size limit");
                if (mob) {
                    // a mob texture never costs the block textures: an odd or too large one is left out (the mob
                    // stays a coloured block), and they have their own pixel budget
                    try {
                        SurfaceTexture image = SurfaceTexture.read(bytes, 1024);
                        if (mobPixels + (long) image.width * image.height > 4_194_304) continue;
                        mobPixels += (long) image.width * image.height;
                        String rest = name.substring(TextureJar.ENTITY.length());
                        entities.put(rest.substring(0, rest.length() - 4), image);
                    } catch (IOException | RuntimeException unreadable) {
                        // stays out
                    }
                } else if (png) {
                    SurfaceTexture image = SurfaceTexture.read(bytes, 1024);
                    decoded += (long) image.width * image.height;
                    if (decoded > 16_777_216) throw new IOException("Texture pixel budget exceeded");
                    images.put(name.substring("assets/minecraft/textures/".length(), name.length() - 4), image);
                } else {
                    try {
                        JsonObject object = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
                        (model ? models : states).put(name.substring((model ? "assets/minecraft/models/" : "assets/minecraft/blockstates/").length(), name.length() - 5), object);
                    } catch (RuntimeException invalid) {
                        throw new IOException("Invalid model asset: " + name, invalid);
                    }
                }
            }
        }
        return new BlockTextures(images, entities, models, states, null);
    }
    int sample(BlockData data, BlockFace face, Vector point, int fallback) {
        return sample(data, face, point.getX(), point.getY(), point.getZ(), fallback, 0);
    }
    /**
     * Colour of {@code face} at block-local point (x, y, z). {@code footprint} is the width in blocks one photo sample
     * covers there; 0 reads the nearest texel (1.22.0), larger values average the texels it covers.
     */
    int sample(BlockData data, BlockFace face, double x, double y, double z, int fallback, double footprint) {
        if (face == null) return fallback;
        try {
            if (images.isEmpty()) return generated == null ? fallback : generated.sample(data, face, x, y, z, fallback, footprint);
            Prepared prepared = byData.get(data);
            if (prepared == null) {
                if (byData.size() >= 4096) byData.clear();
                prepared = prepared(data.getAsString());
                byData.put(data, prepared);
            }
            if (prepared == NONE && generated != null) return generated.sample(data, face, x, y, z, fallback, footprint);
            return paint(prepared, face, x, y, z, fallback, footprint);
        } catch (RuntimeException invalidModel) {
            return fallback;
        }
    }
    int sample(String state, BlockFace face, double x, double y, double z, int fallback) {
        return sample(state, face, x, y, z, fallback, 0);
    }
    int sample(String state, BlockFace face, double x, double y, double z, int fallback, double footprint) {
        if (face == null) return fallback;
        try {
            Prepared prepared = images.isEmpty() ? NONE : prepared(state);
            if (prepared == NONE && generated != null) {
                int bracket = state.indexOf('[');
                String name = bracket < 0 ? state : state.substring(0, bracket);
                int at = state.indexOf("axis=");
                String axis = at < 0 ? "Y" : state.substring(at + 5, at + 6).toUpperCase(java.util.Locale.ROOT);
                int f = state.indexOf("facing=");
                BlockFace facing = null;
                if (f >= 0) {
                    int stop = f + 7;
                    while (stop < state.length() && Character.isLetter(state.charAt(stop))) stop++;
                    try { facing = BlockFace.valueOf(state.substring(f + 7, stop).toUpperCase(java.util.Locale.ROOT)); } catch (IllegalArgumentException ignored) { }
                }
                return generated.sample(name, axis, facing, state.contains("lit=true"), face, x, y, z, fallback, footprint);
            }
            return paint(prepared, face, x, y, z, fallback, footprint);
        } catch (RuntimeException invalidModel) {
            return fallback;
        }
    }
    private Prepared prepared(String state) {
        Prepared found = resolved.get(state);
        if (found == null) {
            if (resolved.size() >= 4096) resolved.clear();
            try {
                Selection selection = select(state);
                found = selection == null ? NONE : prepare(selection);
            } catch (RuntimeException invalid) {
                found = NONE;
            }
            resolved.put(state, found);
        }
        return found;
    }
    private Prepared prepare(Selection selected) {
        Face[][] faces = new Face[6][];
        for (int s = 0; s < 6; s++) {
            List<Face> list = new ArrayList<>();
            for (JsonElement element : selected.model.elements) {
                JsonObject obj = element.getAsJsonObject();
                JsonObject all = obj.getAsJsonObject("faces");
                if (all == null || !all.has(SIDES[s])) continue;
                JsonObject f = all.getAsJsonObject(SIDES[s]);
                if (!f.has("texture")) continue;
                SurfaceTexture image = images.get(texture(f.get("texture").getAsString(), selected.model.textures));
                if (image == null) continue;
                double[] uv = null;
                if (f.has("uv")) {
                    JsonArray a = f.getAsJsonArray("uv");
                    uv = a.size() == 4 ? new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(), a.get(3).getAsDouble()} : new double[0];
                }
                int rotation = f.has("rotation") ? Math.floorMod(f.get("rotation").getAsInt() / 90, 4) : 0;
                list.add(new Face(bounds(obj, "from", 0), bounds(obj, "to", 1), image, uv, rotation, f.has("tintindex")));
            }
            faces[s] = list.toArray(Face[]::new);
        }
        // a model whose textures are all missing from the pack counts as not covered (generated textures take over)
        boolean any = false;
        for (Face[] side : faces) any |= side.length > 0;
        if (!any) return NONE;
        return new Prepared(selected.x, selected.y, faces);
    }
    private static int paint(Prepared selected, BlockFace face, double x, double y, double z, int fallback, double footprint) {
        if (selected == NONE) return fallback;
        double[] p = unrotate(x - .5, y - .5, z - .5, selected.x, selected.y);
        double[] normal = unrotate(face.getModX(), face.getModY(), face.getModZ(), selected.x, selected.y);
        int side = normal[1] > .5 ? 0 : normal[1] < -.5 ? 1 : normal[0] > .5 ? 5 : normal[0] < -.5 ? 4 : normal[2] > .5 ? 3 : 2;
        x = p[0] + .5;
        y = p[1] + .5;
        z = p[2] + .5;
        double u = switch (side) {
            case 2 -> 1 - x;
            case 4 -> z;
            case 5 -> 1 - z;
            default -> x;
        };
        double v = switch (side) {
            case 0 -> z;
            case 1 -> 1 - z;
            default -> 1 - y;
        };
        int result = fallback;
        for (Face f : selected.faces[side]) {
            double[] from = f.from, to = f.to;
            if (x < from[0] - .001 || x > to[0] + .001 || y < from[1] - .001 || y > to[1] + .001 || z < from[2] - .001 || z > to[2] + .001) continue;
            double a = u, b = v;
            if (f.uv != null) {
                double xx = (x - from[0]) / Math.max(.0001, to[0] - from[0]), yy = (y - from[1]) / Math.max(.0001, to[1] - from[1]), zz = (z - from[2]) / Math.max(.0001, to[2] - from[2]);
                a = switch (side) {
                    case 2 -> 1 - xx;
                    case 4 -> zz;
                    case 5 -> 1 - zz;
                    default -> xx;
                };
                b = switch (side) {
                    case 0 -> zz;
                    case 1 -> 1 - zz;
                    default -> 1 - yy;
                };
            }
            for (int i = 0; i < f.rotation; i++) {
                double old = a;
                a = 1 - b;
                b = old;
            }
            if (f.uv != null && f.uv.length == 4) {
                a = (f.uv[0] + a * (f.uv[2] - f.uv[0])) / 16;
                b = (f.uv[1] + b * (f.uv[3] - f.uv[1])) / 16;
            }
            int texel = footprint > 0 ? f.image.sample(a, b, footprint * f.image.frame()) : f.image.sample(a, b);
            result = SurfaceTexture.composite(texel, result, fallback, f.tinted);
        }
        return result;
    }
    private static double[] bounds(JsonObject obj, String key, double defaultValue) {
        if (!obj.has(key)) return new double[]{defaultValue, defaultValue, defaultValue};
        JsonArray a = obj.getAsJsonArray(key);
        return new double[]{a.get(0).getAsDouble() / 16, a.get(1).getAsDouble() / 16, a.get(2).getAsDouble() / 16};
    }
    private Selection select(String full) {
        int bracket = full.indexOf('[');
        String name = key(bracket < 0 ? full : full.substring(0, bracket));
        Map<String, String> props = new HashMap<>();
        if (bracket >= 0) for (String pair : full.substring(bracket + 1, full.length() - 1).split(",")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) props.put(parts[0], parts[1]);
        }
        JsonObject definition = states.get(name), variant = null;
        if (definition != null && definition.has("variants")) for (var entry : definition.getAsJsonObject("variants").entrySet()) {
            boolean match = true;
            for (String term : entry.getKey().split(",")) if (!term.isEmpty()) {
                String[] pair = term.split("=", 2);
                if (pair.length != 2 || !Arrays.asList(pair[1].split("\\|")).contains(props.get(pair[0]))) {
                    match = false;
                    break;
                }
            }
            if (match) {
                JsonElement value = entry.getValue();
                variant = (value.isJsonArray() ? value.getAsJsonArray().get(0) : value).getAsJsonObject();
                break;
            }
        }
        String modelName = variant != null && variant.has("model") ? variant.get("model").getAsString() : "block/" + name;
        Model model = model(key(modelName), new HashSet<>());
        if (model == null) return null;
        return new Selection(model, variant != null && variant.has("x") ? variant.get("x").getAsInt() : 0, variant != null && variant.has("y") ? variant.get("y").getAsInt() : 0);
    }
    private Model model(String name, Set<String> seen) {
        if (seen.size() >= 16 || !seen.add(name)) return null;
        JsonObject obj = models.get(name);
        if (obj == null) return null;
        Model parent = obj.has("parent") ? model(key(obj.get("parent").getAsString()), seen) : null;
        Map<String, String> textures = new HashMap<>();
        if (parent != null) textures.putAll(parent.textures);
        if (obj.has("textures")) obj.getAsJsonObject("textures").entrySet().forEach(e -> textures.put(e.getKey(), e.getValue().getAsString()));
        return new Model(textures, obj.has("elements") ? obj.getAsJsonArray("elements") : parent == null ? new JsonArray() : parent.elements);
    }
    private static String texture(String ref, Map<String, String> definitions) {
        Set<String> seen = new HashSet<>();
        while (ref.startsWith("#") && seen.size() < 16 && seen.add(ref)) ref = definitions.getOrDefault(ref.substring(1), "");
        return key(ref);
    }
    private static String key(String name) {
        return name.startsWith("minecraft:") ? name.substring(10) : name;
    }
    private static double[] unrotate(double x, double y, double z, int rx, int ry) {
        for (int i = 0; i < Math.floorMod(ry / 90, 4); i++) {
            double old = x;
            x = -z;
            z = old;
        }
        for (int i = 0; i < Math.floorMod(rx / 90, 4); i++) {
            double old = y;
            y = z;
            z = -old;
        }
        return new double[]{x, y, z};
    }
}
