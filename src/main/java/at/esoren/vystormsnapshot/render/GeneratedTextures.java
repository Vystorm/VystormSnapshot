package at.esoren.vystormsnapshot.render;

import static at.esoren.vystormsnapshot.render.internal.TexturePainter.BARK;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.BOTTOM;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.END;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.FRONT;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.LIT;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.SIDE;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.SIZE;
import static at.esoren.vystormsnapshot.render.internal.TexturePainter.TOP;

import at.esoren.vystormsnapshot.render.internal.TexturePainter;
import at.esoren.vystormsnapshot.render.internal.TexturePattern;
import at.esoren.vystormsnapshot.render.internal.TextureRules;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Orientable;

/**
 * Block textures Snapshot draws itself (1.25.0), so a fresh install takes photos with recognisable surfaces (stone grain,
 * planks, bark, leaves, bricks, ores ...) without any file. Every texture is 16×16 texels, made in memory from the block's
 * map colour, a tone of our own per material family (map colours are darker or louder than the blocks look in the game)
 * and one of the procedural patterns of {@link TexturePainter}, chosen by {@link TextureRules} on the block's name.
 * Nothing here is copied, traced or derived from Minecraft's own texture files: the patterns are plain code (hash noise, stripes, grids, rings, clusters)
 * and the colours are our own choices. Deterministic: the noise is seeded by the block name, so the same block always
 * looks the same. Textures are built on first use and kept (one per block name, face group and base colour); no file is
 * read or written.
 *
 * <p>Priority in the renderer: textures.zip (the admin's own or the Mojang download) first, these second, the flat map
 * colour last.
 * Any thread. Internal, not API.
 */
public final class GeneratedTextures {
    /** Caches a generated surface for a material and face. Any thread. */
    private record Entry(int base, SurfaceTexture texture) {}

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    int size() { return cache.size(); }

    /** Colour of {@code face} at block-local point (x, y, z), as {@link BlockTextures#sample} does for a pack. */
    int sample(BlockData data, BlockFace face, double x, double y, double z, int base, double footprint) {
        String axis = data instanceof Orientable o ? o.getAxis().name() : "Y";
        BlockFace facing = data instanceof Directional d ? d.getFacing() : null;
        boolean lit = data instanceof Lightable l && l.isLit();
        return sample(data.getMaterial().name(), axis, facing, lit, face, x, y, z, base, footprint);
    }

    /**
     * {@code name} is the block's material name (OAK_LOG) or a namespaced id (minecraft:oak_log); {@code axis} is X, Y or
     * Z for logs and other blocks that lie in a direction. {@code base} is the map colour (0xRRGGBB); 0 means "no colour"
     * and is returned as it is.
     */
    int sample(String name, String axis, BlockFace face, double x, double y, double z, int base, double footprint) {
        return sample(name, axis, null, false, face, x, y, z, base, footprint);
    }

    /** As above, with the side a block faces ({@code facing}, may be null) and whether it burns ({@code lit}). */
    int sample(String name, String axis, BlockFace facing, boolean lit, BlockFace face, double x, double y, double z, int base, double footprint) {
        if (face == null || base == 0) return base;
        String key = name.startsWith("minecraft:") ? name.substring(10).toUpperCase(Locale.ROOT) : name.toUpperCase(Locale.ROOT);
        TexturePattern pattern = TextureRules.pattern(key);
        double u, v;
        switch (face) {
            case UP -> { u = x; v = z; }
            case DOWN -> { u = x; v = 1 - z; }
            case NORTH -> { u = 1 - x; v = 1 - y; }
            case SOUTH -> { u = x; v = 1 - y; }
            case WEST -> { u = z; v = 1 - y; }
            case EAST -> { u = 1 - z; v = 1 - y; }
            default -> { return base; }
        }
        int part = face == BlockFace.UP ? TOP : face == BlockFace.DOWN ? BOTTOM : SIDE;
        if (TextureRules.axial(pattern, key)) {
            String a = axis == null ? "Y" : axis;
            boolean end = switch (a) {
                case "X" -> face == BlockFace.EAST || face == BlockFace.WEST;
                case "Z" -> face == BlockFace.NORTH || face == BlockFace.SOUTH;
                default -> face == BlockFace.UP || face == BlockFace.DOWN;
            };
            part = end ? END : BARK;
            // stripes run along the texture's v: turn it where the block lies across
            if (!end && (("X".equals(a) && (face == BlockFace.UP || face == BlockFace.DOWN || face == BlockFace.NORTH || face == BlockFace.SOUTH))
                    || ("Z".equals(a) && (face == BlockFace.EAST || face == BlockFace.WEST)))) {
                double old = u;
                u = v;
                v = old;
            }
        } else if ((pattern == TexturePattern.FURNACE || pattern == TexturePattern.CHEST) && facing != null && face == facing) {
            part = lit && pattern == TexturePattern.FURNACE ? LIT : FRONT;
        } else if (!TextureRules.sided(pattern)) {
            part = SIDE; // blocks that look the same on every side
        }
        SurfaceTexture texture = texture(key, pattern, part, base & 0xffffff);
        int texel = footprint > 0 ? texture.sample(u, v, footprint * SIZE) : texture.sample(u, v);
        return texel & 0xffffff;
    }

    private SurfaceTexture texture(String name, TexturePattern pattern, int part, int base) {
        String key = name + '|' + part;
        Entry entry = cache.get(key);
        if (entry != null && entry.base == base) return entry.texture;
        if (cache.size() >= 4096) cache.clear();
        SurfaceTexture made = new SurfaceTexture(SIZE, SIZE, TexturePainter.pixels(name, pattern, part, base));
        cache.put(key, new Entry(base, made));
        return made;
    }

    /**
     * Blocks that give off light: the renderer keeps them bright even in a dark cave or on a face turned away (1.25.0).
     * Only blocks that always glow; a redstone lamp is left out (it may be off).
     */
    static boolean glows(org.bukkit.Material material) {
        return GLOWING.computeIfAbsent(material, m -> TextureRules.glows(m.name()));
    }

    private static final Map<org.bukkit.Material, Boolean> GLOWING = new ConcurrentHashMap<>();

}
