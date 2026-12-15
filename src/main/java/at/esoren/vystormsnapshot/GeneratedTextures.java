package at.esoren.vystormsnapshot;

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
 * and one of the procedural patterns below, chosen by rules on the block's name. Nothing here is copied, traced or
 * derived from Minecraft's own texture files: the patterns are plain code (hash noise, stripes, grids, rings, clusters)
 * and the colours are our own choices. Deterministic: the noise is seeded by the block name, so the same block always
 * looks the same. Textures are built on first use and kept (one per block name, face group and base colour); no file is
 * read or written.
 *
 * <p>Priority in the renderer: textures.zip (the admin's own or the Mojang download) first, these second, the flat map
 * colour last.
 */
final class GeneratedTextures {
    static final int SIZE = 16;

    /** The procedural patterns. */
    enum Pattern {
        STONE, COBBLE, ORE, PLANKS, LOG, LEAVES, BRICK, STONE_BRICKS, TILES, SAND, GRAVEL, DIRT, GRASS, WOOL, CONCRETE,
        GLASS, WATER, LAVA, ICE, LAYERS, METAL, POLISHED,
        // round 2
        DEEPSLATE, SANDSTONE, HAY, LIGHT, BOOKSHELF, CRAFTING_TABLE, FURNACE, CHEST, DOOR, TRAPDOOR, PLANT
    }

    /**
     * Which faces share one texture: the top, the sides, the bottom. Blocks that lie in a direction (logs, hay, deepslate)
     * use END for the faces the axis points at and BARK for the others; FRONT is the facing side of a furnace (LIT when
     * it burns).
     */
    private static final int TOP = 0, SIDE = 1, BOTTOM = 2, END = 3, BARK = 4, FRONT = 5, LIT = 6;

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
        Pattern pattern = pattern(key);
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
        if (axial(pattern, key)) {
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
        } else if ((pattern == Pattern.FURNACE || pattern == Pattern.CHEST) && facing != null && face == facing) {
            part = lit && pattern == Pattern.FURNACE ? LIT : FRONT;
        } else if (!sided(pattern)) {
            part = SIDE; // blocks that look the same on every side
        }
        SurfaceTexture texture = texture(key, pattern, part, base & 0xffffff);
        int texel = footprint > 0 ? texture.sample(u, v, footprint * SIZE) : texture.sample(u, v);
        return texel & 0xffffff;
    }

    private static boolean axial(Pattern pattern, String n) {
        return pattern == Pattern.LOG || pattern == Pattern.HAY || pattern == Pattern.DEEPSLATE
                || pattern == Pattern.LAYERS && (n.equals("BONE_BLOCK") || n.equals("BASALT") || n.equals("POLISHED_BASALT"));
    }

    /** Patterns with their own top and bottom. */
    private static boolean sided(Pattern pattern) {
        return switch (pattern) {
            case GRASS, LAYERS, SANDSTONE, BOOKSHELF, CRAFTING_TABLE, FURNACE, CHEST, LIGHT -> true;
            default -> false;
        };
    }

    private SurfaceTexture texture(String name, Pattern pattern, int part, int base) {
        String key = name + '|' + part;
        Entry entry = cache.get(key);
        if (entry != null && entry.base == base) return entry.texture;
        if (cache.size() >= 4096) cache.clear();
        SurfaceTexture made = new SurfaceTexture(SIZE, SIZE, pixels(name, pattern, part, base));
        cache.put(key, new Entry(base, made));
        return made;
    }

    /** The pattern for a block name. Order matters: the first matching rule wins. */
    static Pattern pattern(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        if (n.contains("GLASS")) return Pattern.GLASS;
        if (n.endsWith("_ORE") || n.equals("ANCIENT_DEBRIS") || n.equals("GILDED_BLACKSTONE")) return Pattern.ORE;
        if (light(n)) return Pattern.LIGHT;
        if (n.endsWith("_TRAPDOOR")) return Pattern.TRAPDOOR;
        if (n.endsWith("_DOOR")) return Pattern.DOOR;
        if (n.equals("BOOKSHELF")) return Pattern.BOOKSHELF;
        if (n.equals("CRAFTING_TABLE")) return Pattern.CRAFTING_TABLE;
        if (n.equals("FURNACE") || n.equals("BLAST_FURNACE") || n.equals("SMOKER")) return Pattern.FURNACE;
        if (n.equals("CHEST") || n.equals("TRAPPED_CHEST")) return Pattern.CHEST;
        if (n.equals("HAY_BLOCK")) return Pattern.HAY;
        if (plant(n)) return Pattern.PLANT;
        if (n.contains("LEAVES") || n.contains("WART_BLOCK") || n.equals("AZALEA") || n.equals("FLOWERING_AZALEA") || n.startsWith("MOSS_")
                || n.startsWith("PALE_MOSS_")) return Pattern.LEAVES;
        if (n.contains("NYLIUM")) return Pattern.DIRT;
        if (n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM") || n.endsWith("_HYPHAE") || n.equals("BAMBOO_BLOCK")
                || n.equals("STRIPPED_BAMBOO_BLOCK") || n.equals("MUSHROOM_STEM")) return Pattern.LOG;
        if (n.contains("PLANKS") || n.contains("BAMBOO_MOSAIC") || wooden(n)) return Pattern.PLANKS;
        if (n.equals("GRASS_BLOCK") || n.equals("MYCELIUM") || n.equals("PODZOL") || n.equals("DIRT_PATH")) return Pattern.GRASS;
        if (n.contains("TILES") || n.startsWith("CUT_") || n.contains("_CUT_") || n.contains("CHISELED")) return Pattern.TILES;
        if (n.contains("BRICK")) {
            return n.startsWith("BRICK") || n.equals("BRICKS") || n.contains("MUD_BRICK") ? Pattern.BRICK : Pattern.STONE_BRICKS;
        }
        if (n.contains("COBBLE")) return Pattern.COBBLE;
        if (n.contains("WATER") || n.equals("BUBBLE_COLUMN") || n.equals("KELP_PLANT") || n.equals("SEAGRASS")) return Pattern.WATER;
        if (n.contains("LAVA") || n.equals("MAGMA_BLOCK")) return Pattern.LAVA;
        if (n.contains("ICE")) return Pattern.ICE;
        if (n.equals("DEEPSLATE") || n.equals("INFESTED_DEEPSLATE") || n.equals("REINFORCED_DEEPSLATE")) return Pattern.DEEPSLATE;
        if (n.contains("SANDSTONE") && !n.startsWith("SMOOTH_")) return Pattern.SANDSTONE;
        if (n.equals("BASALT") || n.equals("SMOOTH_BASALT") || n.equals("POLISHED_BASALT") || n.equals("DRIPSTONE_BLOCK")
                || n.equals("BONE_BLOCK") || n.contains("CHAIN")) return Pattern.LAYERS;
        if (n.contains("GRAVEL")) return Pattern.GRAVEL;
        if (n.startsWith("SMOOTH_SANDSTONE") || n.startsWith("SMOOTH_RED_SANDSTONE")) return Pattern.POLISHED;
        if (n.contains("SAND") || n.contains("POWDER") || n.contains("SNOW") || n.equals("SOUL_SOIL") || n.equals("CLAY")) return Pattern.SAND;
        if (n.contains("DIRT") || n.contains("MUD") || n.equals("FARMLAND") || n.equals("SOUL_SAND")) return Pattern.DIRT;
        if (n.contains("WOOL") || n.contains("CARPET")) return Pattern.WOOL;
        if (n.contains("CONCRETE") || n.contains("TERRACOTTA") || n.contains("SHULKER") || n.endsWith("_BED")) return Pattern.CONCRETE;
        if (metal(n)) return Pattern.METAL;
        if (n.contains("QUARTZ") || n.contains("PURPUR") || n.startsWith("SMOOTH_") || n.startsWith("POLISHED_") || n.contains("PRISMARINE")
                || n.equals("OBSIDIAN") || n.equals("CRYING_OBSIDIAN")) return Pattern.POLISHED;
        return Pattern.STONE;
    }

    private static final String[] WOODS = {"OAK_", "SPRUCE_", "BIRCH_", "JUNGLE_", "ACACIA_", "DARK_OAK_", "MANGROVE_", "CHERRY_", "PALE_OAK_",
            "BAMBOO_", "CRIMSON_", "WARPED_"};
    private static final String[] WOODEN_THINGS = {"CRAFTING_TABLE", "BOOKSHELF", "CHEST", "BARREL", "COMPOSTER", "LECTERN", "NOTE_BLOCK",
            "JUKEBOX", "CARTOGRAPHY_TABLE", "FLETCHING_TABLE", "SMITHING_TABLE", "LOOM", "BEEHIVE", "SCAFFOLDING"};

    private static boolean wooden(String n) {
        for (String thing : WOODEN_THINGS) if (n.contains(thing)) return true;
        for (String wood : WOODS) if (n.startsWith(wood) || n.startsWith("STRIPPED_" + wood)) return true;
        return false;
    }

    private static boolean metal(String n) {
        if (n.startsWith("RAW_")) return false;
        if (n.contains("COPPER")) return true;
        for (String m : new String[]{"IRON_BLOCK", "GOLD_BLOCK", "DIAMOND_BLOCK", "EMERALD_BLOCK", "NETHERITE_BLOCK", "LAPIS_BLOCK",
                "REDSTONE_BLOCK", "AMETHYST_BLOCK", "IRON_BARS", "ANVIL", "HOPPER", "CAULDRON", "LODESTONE", "HEAVY_CORE"}) if (n.contains(m)) return true;
        return false;
    }

    /** Light sources drawn as glowing blocks. */
    private static boolean light(String n) {
        return n.contains("LANTERN") && !n.equals("JACK_O_LANTERN") || n.endsWith("TORCH") || n.equals("GLOWSTONE") || n.equals("SHROOMLIGHT")
                || n.endsWith("FROGLIGHT") || n.equals("END_ROD") || n.equals("REDSTONE_LAMP");
    }

    /**
     * Blocks that give off light: the renderer keeps them bright even in a dark cave or on a face turned away (1.25.0).
     * Only blocks that always glow; a redstone lamp is left out (it may be off).
     */
    static boolean glows(org.bukkit.Material material) {
        return GLOWING.computeIfAbsent(material, m -> glows(m.name()));
    }

    private static final Map<org.bukkit.Material, Boolean> GLOWING = new ConcurrentHashMap<>();

    static boolean glows(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        return n.contains("LANTERN") || n.endsWith("TORCH") && !n.startsWith("REDSTONE") || n.equals("GLOWSTONE") || n.equals("SHROOMLIGHT")
                || n.endsWith("FROGLIGHT") || n.equals("END_ROD") || n.equals("LAVA") || n.equals("MAGMA_BLOCK") || n.equals("BEACON")
                || n.equals("FIRE") || n.equals("SOUL_FIRE");
    }

    private static final String[] PLANTS = {"SAPLING", "TULIP", "FERN", "SHORT_GRASS", "TALL_GRASS", "DANDELION", "POPPY", "BLUE_ORCHID",
            "ALLIUM", "AZURE_BLUET", "OXEYE_DAISY", "CORNFLOWER", "LILY_OF_THE_VALLEY", "WITHER_ROSE", "SUNFLOWER", "LILAC", "ROSE_BUSH",
            "PEONY", "WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "SWEET_BERRY_BUSH", "DEAD_BUSH", "SUGAR_CANE", "TORCHFLOWER",
            "PITCHER_PLANT", "PITCHER_CROP", "VINE", "BUSH", "PINK_PETALS", "WILDFLOWERS", "LEAF_LITTER", "SEA_PICKLE", "MUSHROOM",
            "ROOTS", "SPROUTS", "CAVE_VINES", "SPORE_BLOSSOM", "HANGING_ROOTS", "BIG_DRIPLEAF", "SMALL_DRIPLEAF", "MELON_STEM",
            "PUMPKIN_STEM", "CACTUS_FLOWER", "FIREFLY_BUSH", "EYEBLOSSOM"};

    private static boolean plant(String n) {
        if (n.endsWith("_BLOCK") || n.startsWith("POTTED_") || n.equals("MUSHROOM_STEM") || n.contains("MANGROVE_ROOTS")) return false;
        for (String p : PLANTS) if (n.contains(p)) return true;
        return false;
    }

    /** The colour of the mineral in an ore, chosen by its name. */
    static int speck(String n) {
        if (n.contains("DIAMOND")) return 0x5ee6e0;
        if (n.contains("EMERALD")) return 0x22d060;
        if (n.contains("LAPIS")) return 0x2a50c8;
        if (n.contains("REDSTONE")) return 0xe01c1c;
        if (n.contains("GOLD")) return 0xf6d23a;
        if (n.contains("COPPER")) return 0xe07a48;
        if (n.contains("IRON")) return 0xdcb49a;
        if (n.contains("COAL")) return 0x2a2a2a;
        if (n.contains("QUARTZ")) return 0xeee6dc;
        if (n.contains("DEBRIS")) return 0x6e4c40;
        return 0xe0e0e0;
    }

    /** Flower heads (our own picks), for plants whose map colour is only the leaf green. */
    static int bloom(String n) {
        if (n.contains("POPPY") || n.contains("RED_TULIP") || n.contains("ROSE")) return 0xd02a24;
        if (n.contains("DANDELION") || n.contains("SUNFLOWER")) return 0xf2d23a;
        if (n.contains("ORCHID") || n.contains("CORNFLOWER")) return 0x3a8ae0;
        if (n.contains("ALLIUM") || n.contains("LILAC")) return 0xb46ad8;
        if (n.contains("PINK") || n.contains("PEONY")) return 0xf0a0c8;
        if (n.contains("ORANGE_TULIP") || n.contains("TORCHFLOWER")) return 0xf08a30;
        if (n.contains("BLUET") || n.contains("DAISY") || n.contains("WHITE_TULIP") || n.contains("LILY")) return 0xeeeee4;
        if (n.contains("WHEAT")) return 0xd8c060;
        if (n.contains("CARROT")) return 0xe8862a;
        if (n.contains("BEETROOT")) return 0xa8283a;
        if (n.contains("BERRY")) return 0xc02030;
        return -1;
    }

    // ---------------------------------------------------------------- tone: our own colour per material family

    /**
     * The colour a block's texture is built around. A map colour is the block's colour as a map shows it: grey stone is
     * darker than it looks in the game, deepslate hardly differs from stone, hay and plain terracotta are a loud yellow
     * and orange, leaves a pure green. These are our own corrections by eye, per family, nothing sampled from a texture.
     */
    static int tone(String n, Pattern pattern, int base) {
        if (n.contains("DEEPSLATE") || n.equals("REINFORCED_DEEPSLATE")) return mix(shade(base, .8), 0x3a3a44, .22);
        if (n.equals("HAY_BLOCK")) return mix(base, 0xc48c2a, .78);
        if (n.equals("TERRACOTTA")) return mix(base, 0x9a5e44, .7);
        if (pattern == Pattern.BRICK && (n.startsWith("BRICK") || n.equals("BRICKS"))) return mix(base, 0x9e5c4a, .5);
        if (pattern == Pattern.LEAVES && n.contains("LEAVES")) return mix(base, 0x2e6a22, .45);
        if (pattern == Pattern.PLANT) return mix(base, 0x3e7c2a, .4);
        if (pattern == Pattern.GRASS && n.equals("GRASS_BLOCK")) return mix(shade(base, .84), 0x5a8f34, .35);
        if (pattern == Pattern.PLANKS || pattern == Pattern.DOOR || pattern == Pattern.TRAPDOOR) return shade(base, 1.1);
        if (pattern == Pattern.SAND || pattern == Pattern.SANDSTONE) return n.contains("RED") ? base : mix(base, 0xdcd0a2, .3);
        // plain greys between dark and light (stone, cobblestone, andesite, gravel, stone bricks, furnaces): brighter
        int r = base >> 16 & 255, g = base >> 8 & 255, b = base & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max - min < 14 && max >= 70 && max <= 140) {
            if (n.equals("SMOOTH_STONE") || n.startsWith("SMOOTH_STONE_")) return shade(base, 1.45);
            return shade(base, pattern == Pattern.STONE || pattern == Pattern.ORE ? 1.46 : pattern == Pattern.GRAVEL ? 1.3 : 1.2);
        }
        return base;
    }

    // ---------------------------------------------------------------- pattern drawing

    /** 16×16 ARGB texels (opaque) for one block, face group and base colour. */
    static int[] pixels(String name, Pattern pattern, int part, int base) {
        int seed = name.hashCode() * 31 + part;
        int toned = tone(name, pattern, base);
        int[] px = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) px[y * SIZE + x] = texel(name, pattern, part, toned, seed, x, y);
        if (pattern == Pattern.ORE) ore(px, name, name.hashCode());
        if (name.startsWith("MOSSY_")) moss(px, seed);
        if (name.startsWith("CRACKED_")) cracks(px, seed);
        for (int i = 0; i < px.length; i++) px[i] |= 0xff000000;
        return px;
    }

    private static int texel(String name, Pattern pattern, int part, int base, int seed, int x, int y) {
        double n = noise(seed, x, y);         // -1 .. 1, per texel
        double s = smooth(seed, x, y, 4);     // -1 .. 1, soft blobs about 4 texels wide
        return switch (pattern) {
            case STONE -> stone(base, seed, x, y, n);
            case POLISHED -> {
                double edge = x == 0 || y == 0 ? 1.12 : x == 15 || y == 15 ? .8 : 1;
                yield shade(base, edge * (1 + .03 * n + .03 * s));
            }
            case COBBLE -> cobble(base, seed, x, y, n);
            case ORE -> name.startsWith("DEEPSLATE_") ? deepslate(base, seed, BARK, x, y, n) : stone(base, seed, x, y, n);
            case PLANKS -> planks(base, seed, x, y, n);
            case LOG -> part == END ? rings(base, seed, x, y, n) : name.contains("BIRCH") && !name.startsWith("STRIPPED_") ? birch(seed, x, y, n) : bark(base, seed, x, y, n);
            case LEAVES -> {
                double clump = .7 * smooth(seed, x, y, 4) + .55 * n;
                if (hash01(seed ^ 0x1f3d, x, y) > .93) yield shade(base, .42); // gaps between the leaves
                yield shade(base, clump > .55 ? 1.18 : clump > 0 ? 1.0 : clump > -.45 ? .84 : .64);
            }
            case BRICK -> brick(base, seed, x, y, n);
            case STONE_BRICKS -> {
                int row = y / 8, off = (row & 1) * 8;
                boolean grout = y % 8 == 7 || (x + off) % 16 == 15;
                if (grout) yield shade(base, .62 + .04 * n);
                boolean lit = y % 8 == 0 || (x + off) % 16 == 0;
                boolean dim = y % 8 == 6 || (x + off) % 16 == 14;
                double grain = .6 * smooth(seed, x, y, 4) + .4 * n;
                yield shade(base, (lit ? 1.1 : dim ? .88 : 1) * (grain > .5 ? 1.06 : grain < -.5 ? .93 : 1));
            }
            case TILES -> {
                boolean grout = x % 8 == 7 || y % 8 == 7;
                if (grout) yield shade(base, .7);
                boolean lit = x % 8 == 0 || y % 8 == 0;
                int tile = (x / 8) + 2 * (y / 8);
                yield shade(base, (lit ? 1.1 : 1) * (.95 + .08 * hash01(seed, tile, 3)) + .03 * n);
            }
            case SAND -> {
                double h = hash01(seed ^ 0x51ed, x, y);
                yield shade(base, (h > .88 ? 1.08 : h < .1 ? .84 : h < .3 ? .93 : 1) + .03 * s);
            }
            case GRAVEL -> {
                double pebble = .7 * smooth(seed, x, y, 2) + .45 * n;
                int stone = hash01(seed, x / 3, y / 3) > .8 ? mix(base, 0x8a7a6c, .4) : base;
                yield shade(stone, pebble > .5 ? 1.2 : pebble > 0 ? 1.0 : pebble > -.45 ? .84 : .66);
            }
            case DIRT -> {
                double clod = .7 * smooth(seed, x, y, 2) + .45 * n;
                if (hash01(seed ^ 0x2b, x, y) > .95) yield shade(base, 1.25); // small pebbles
                yield shade(base, clod > .55 ? 1.12 : clod > -.1 ? 1.0 : clod > -.55 ? .88 : .74);
            }
            case GRASS -> grass(base, seed, part, x, y, n, s);
            case WOOL -> {
                // knitted rows: a soft zig-zag every two texels, a few loose fibres
                double knit = ((x + (y & 1)) & 1) == 0 ? 1.05 : .95;
                double h = hash01(seed ^ 0x77, x, y);
                yield shade(base, knit * (h > .9 ? 1.06 : h < .1 ? .92 : 1) + .03 * s);
            }
            case CONCRETE -> {
                double h = hash01(seed ^ 0x99, x, y);
                yield shade(base, h > .88 ? 1.05 : h < .12 ? .95 : 1);
            }
            case GLASS -> {
                boolean frame = x == 0 || y == 0 || x == 15 || y == 15;
                boolean glint = (x + y == 11 || x + y == 12) && x > 3 && x < 10;
                yield frame ? shade(base, .78) : glint ? mix(base, 0xffffff, .45) : shade(base, 1.04);
            }
            case WATER -> {
                double wave = Math.sin((x * .9 + y * .35) + 2 * s);
                yield shade(base, wave > .55 ? 1.2 : wave < -.6 ? .84 : 1 + .03 * n);
            }
            case LAVA -> {
                double flow = Math.sin(x * .7 + Math.cos(y * .6) * 2 + 2 * s);
                yield flow > .55 ? mix(base, 0xffe060, .55) : flow < -.6 ? shade(base, .75) : shade(base, 1 + .05 * n);
            }
            case ICE -> {
                boolean crack = Math.abs(((x * 3 + y * 5 + (seed & 7)) % 17) - 8) == 0 || (x == (y * 7 + 3) % 16 && y % 3 == 0);
                yield crack ? mix(base, 0xffffff, .5) : shade(base, 1 + .04 * n + .04 * s);
            }
            case LAYERS -> {
                if (part != SIDE && part != BARK) yield shade(base, 1 + .05 * n + .05 * s);
                double band = Math.sin(y * 1.3 + s * .8);
                yield shade(base, 1 + .1 * band + .04 * n);
            }
            case METAL -> {
                boolean light = x == 0 || y == 0 || x == 1 && y < 15 || y == 1 && x < 15;
                boolean dark = x == 15 || y == 15 || x == 14 && y > 0 || y == 14 && x > 0;
                double sheen = (x + y) > 10 && (x + y) < 15 ? 1.06 : 1;
                yield shade(base, light ? 1.16 : dark ? .78 : sheen * (1 + .02 * n));
            }
            case DEEPSLATE -> deepslate(base, seed, part, x, y, n);
            case SANDSTONE -> sandstone(base, seed, part, x, y, n);
            case HAY -> hay(base, seed, part, x, y, n);
            case LIGHT -> glow(name, base, seed, part, x, y, n);
            case BOOKSHELF -> part == SIDE ? books(base, seed, x, y, n) : planks(base, seed, x, y, n);
            case CRAFTING_TABLE -> table(base, seed, part, x, y, n);
            case FURNACE -> furnace(base, seed, part, x, y, n);
            case CHEST -> {
                boolean side = part == SIDE || part == FRONT;
                boolean rim = x == 1 || x == 14 || y == 15 || (side && y == 2) || (!side && (y == 1 || y == 14));
                if (part == FRONT && y >= 5 && y <= 8 && x >= 7 && x <= 8) yield y == 5 ? 0xd8d8d8 : 0xa8a8a8; // latch
                if (side && y == 6) yield shade(base, .6); // lid seam
                yield rim ? shade(base, .62) : planks(base, seed, x, y, n);
            }
            case DOOR -> {
                if (x <= 1 || x >= 14 || y <= 1 || y >= 14) yield shade(base, x <= 1 || y <= 1 ? 1.06 : .8); // frame
                if (y == 7 || y == 8) yield shade(base, y == 7 ? 1.04 : .78); // cross brace
                if ((x - 2) % 4 == 3) yield shade(base, .7); // seams between the vertical boards
                if (x == 12 && (y == 9 || y == 10)) yield 0x3a3a3a; // handle
                yield shade(base, (hash01(seed, (x - 2) / 4, 1) > .5 ? 1.0 : .94) + .04 * n);
            }
            case TRAPDOOR -> {
                if (x <= 1 || x >= 14 || y <= 1 || y >= 14) yield shade(base, x <= 1 || y <= 1 ? 1.08 : .8);
                if (x == 7 || x == 8 || y == 7 || y == 8) yield shade(base, .96 + .04 * n);
                boolean hole = (x % 8 >= 3 && x % 8 <= 4) && (y % 8 >= 3 && y % 8 <= 4);
                yield hole ? shade(base, .42) : shade(base, .9 + .05 * n);
            }
            case PLANT -> plant(name, base, seed, x, y, n);
        };
    }

    // ---------------------------------------------------------------- stone family

    private static int stone(int base, int seed, int x, int y, double n) {
        double a = .55 * smooth(seed, x, y, 8) + .45 * smooth(seed ^ 0x3c, x, y, 4) + .35 * n;
        double f = a > .55 ? 1.12 : a > .1 ? 1.03 : a > -.4 ? .95 : .85;
        // short dark scratches, as stone has
        if (hash01(seed ^ 0x77, x, y) > .9 && a < .2 && hash01(seed ^ 0x78, x + 1, y) > .3) f = .8;
        return shade(base, f);
    }

    private static int deepslate(int base, int seed, int part, int x, int y, double n) {
        if (part == END || part == TOP || part == BOTTOM) {
            // the cut face: dark blotches with lighter flecks
            double a = .6 * smooth(seed, x, y, 4) + .5 * n;
            return shade(base, a > .55 ? 1.14 : a > 0 ? 1.0 : a > -.5 ? .9 : .8);
        }
        // the side: thin layers, slightly wavy, with dark specks
        int wave = (int) Math.round(1.2 * smooth(seed, x, 0, 8));
        int layer = Math.floorMod(y + wave, 16) / 2;
        double t = hash01(seed, 0, layer);
        double f = t > .66 ? 1.14 : t > .33 ? 1.0 : .86;
        if (hash01(seed ^ 0x5a, x, y) > .92) f *= .82;
        return shade(base, f + .03 * n);
    }

    private static int cobble(int base, int seed, int x, int y, double n) {
        // Voronoi stones on a wrapping 4×4 grid of points: dark seams where two stones meet, each stone lit from the top left
        double best = 9, second = 9, bx = 0, by = 0;
        int owner = 0;
        for (int gy = -1; gy <= 4; gy++) for (int gx = -1; gx <= 4; gx++) {
            int wx = Math.floorMod(gx, 4), wy = Math.floorMod(gy, 4);
            double px = gx * 4 + 4 * hash01(seed, wx, wy), py = gy * 4 + 4 * hash01(seed ^ 0x2545f491, wx, wy);
            double d = Math.hypot(x + .5 - px, y + .5 - py);
            if (d < best) { second = best; best = d; owner = wy * 4 + wx; bx = px; by = py; }
            else if (d < second) second = d;
        }
        if (second - best < .9) return shade(base, .58 + .04 * n);
        double slope = (x + .5 - bx) + (y + .5 - by);
        double light = slope < -1.2 ? 1.12 : slope > 1.6 ? .86 : 1;
        double h = hash01(seed, owner, 11);
        return shade(base, light * (h > .66 ? 1.08 : h > .33 ? .98 : .9) + .04 * n);
    }

    private static int brick(int base, int seed, int x, int y, double n) {
        // bricks 7×3 texels in a running bond, light mortar between them, each brick lit on top and shaded below
        int row = y / 4, off = (row & 1) * 4;
        if (y % 4 == 3 || (x + off) % 8 == 7) return shade(mix(base, 0xaca69c, .72), 1 + .05 * n);
        int brick = row * 3 + (x + off) / 8;
        double h = hash01(seed, brick, 7);
        double f = h > .66 ? 1.06 : h > .33 ? .97 : .88;
        double edge = y % 4 == 0 ? 1.08 : y % 4 == 2 ? .9 : 1;
        return shade(base, f * edge + .05 * n);
    }

    private static int sandstone(int base, int seed, int part, int x, int y, double n) {
        double h = hash01(seed ^ 0x51ed, x, y);
        double grain = h > .9 ? 1.06 : h < .1 ? .9 : 1;
        if (part != SIDE) return shade(base, (x == 0 || y == 0 ? 1.04 : x == 15 || y == 15 ? .9 : 1) * grain);
        if (y <= 2) return shade(base, 1.06 * grain);
        if (y == 3 || y == 12) return shade(base, .84);
        if (y >= 13) return shade(base, .95 * grain);
        int wave = (int) Math.round(.9 * smooth(seed, x, 0, 8));
        return shade(base, (((y + wave) / 2 & 1) == 0 ? 1.0 : .92) * grain);
    }

    // ---------------------------------------------------------------- wood

    private static int planks(int base, int seed, int x, int y, double n) {
        int board = y / 4;
        if (y % 4 == 3) return shade(base, .66);
        int joint = (int) (hash01(seed, board, 5) * 16);
        int dx = Math.floorMod(x - joint, 16);
        if (dx == 0) return shade(base, .7);
        double end = dx == 1 || dx == 15 ? .86 : 1; // the board ends darken at the joint
        double lit = y % 4 == 0 ? 1.05 : 1;
        double g = hash01(seed ^ board, (x + (int) (16 * hash01(seed, board, 9))) / 5, y);
        double grain = g > .7 ? 1.04 : g < .25 ? .92 : 1;
        return shade(base, end * lit * grain * (.96 + .06 * hash01(seed, board, 13)) + .03 * n);
    }

    private static int bark(int base, int seed, int x, int y, double n) {
        // vertical furrows: darker every few texels, broken along the length
        double furrow = Math.sin(x * 1.6 + 1.2 * smooth(seed, x, y, 4));
        double f = furrow > .6 ? .62 : furrow > .1 ? .78 : .92;
        return shade(base, f + .05 * n);
    }

    /** Birch bark: near white with short dark dashes across the trunk. */
    private static int birch(int seed, int x, int y, double n) {
        int white = 0xdcd8d0;
        int dash = (int) (hash01(seed, 0, y) * 16), len = 2 + (int) (hash01(seed, 1, y) * 4);
        boolean dark = hash01(seed, 2, y) > .55 && Math.floorMod(x - dash, 16) < len;
        return dark ? (hash01(seed, x, y) > .5 ? 0x2e2a26 : 0x4a443c) : shade(white, (y % 5 == 0 ? .92 : 1) + .04 * n);
    }

    private static int rings(int base, int seed, int x, int y, double n) {
        double cx = 7.5, cy = 7.5;
        boolean rim = x == 0 || y == 0 || x == 15 || y == 15;
        if (rim) return shade(base, .78);
        int wood = mix(base, 0xc49a5c, .55);
        double r = Math.hypot(x - cx, y - cy) + .6 * noise(seed, x, y);
        return shade(wood, ((int) r % 3 == 0 ? .84 : 1.04) + .03 * n);
    }

    private static final int[] BOOK_COLOURS = {0x8c2c24, 0x2c4080, 0x2e6a30, 0x6c4a2a, 0xb48c4c, 0x5c2c5c, 0x9c6a24};

    private static int books(int base, int seed, int x, int y, double n) {
        if (y <= 1 || y >= 14 || y == 7 || y == 8) return shade(base, y == 1 || y == 8 || y == 15 ? .7 : 1.04); // shelves
        int shelf = y < 7 ? 0 : 1, top = shelf == 0 ? 2 : 9;
        // books one or two texels wide, some shorter
        int book = 0, at = 0;
        while (true) {
            int w = hash01(seed, shelf, book) > .6 ? 2 : 1;
            if (x < at + w) break;
            at += w;
            book++;
        }
        double h = hash01(seed ^ 0x6b, shelf, book);
        if (h < .18) return shade(base, .38); // a gap in the row
        int short_ = h > .8 ? 1 : 0;
        if (y < top + short_) return shade(base, .45);
        int colour = BOOK_COLOURS[(int) (hash01(seed ^ 0x4d, shelf, book) * BOOK_COLOURS.length)];
        return shade(colour, (y == top + short_ ? 1.14 : 1) * (x == at ? 1.06 : 1) + .04 * n);
    }

    private static int table(int base, int seed, int part, int x, int y, double n) {
        if (part == TOP) {
            if (x == 0 || y == 0 || x == 15 || y == 15) return shade(base, .62);
            if (x == 5 || x == 10 || y == 5 || y == 10) return shade(base, .74);
            return shade(mix(base, 0xc89a60, .25), 1.02 + .04 * n);
        }
        if (part == BOTTOM) return planks(base, seed, x, y, n);
        if (y <= 2) return shade(base, y == 2 ? .6 : .9); // the table top's edge
        // a saw and a hammer hanging on the side
        if (x >= 2 && x <= 4 && y >= 5 && y <= 11) return x == 2 ? 0x7a7a7a : 0xb4b4b4;
        if (x == 3 && y >= 12 && y <= 13) return 0x5a3c22;
        if (x >= 10 && x <= 13 && y >= 5 && y <= 6) return 0x8c8c8c;
        if (x == 11 && y >= 7 && y <= 12) return 0x5a3c22;
        return planks(base, seed, x, y, n);
    }

    // ---------------------------------------------------------------- blocks with a face

    private static int furnace(int base, int seed, int part, int x, int y, double n) {
        if (part == TOP || part == BOTTOM) {
            double edge = x == 0 || y == 0 ? 1.12 : x == 15 || y == 15 ? .78 : 1;
            return shade(base, edge * (1 + .04 * n));
        }
        if (part == FRONT || part == LIT) {
            if (x == 0 || x == 15 || y == 0 || y == 15) return shade(base, .78);
            if (y >= 8 && y <= 13 && x >= 3 && x <= 12) {
                if (y == 8 || x == 3 || x == 12) return shade(base, .5);
                if (part == LIT && y >= 10) return y == 10 ? 0xffb040 : (x + y & 1) == 0 ? 0xf08a28 : 0xd8601c;
                return 0x1e1e1e;
            }
            if (y >= 2 && y <= 5 && x >= 3 && x <= 12) return shade(base, y == 2 ? 1.1 : .92); // the lid
            return shade(base, 1 + .04 * n);
        }
        return y <= 1 ? shade(base, y == 0 ? 1.1 : .8) : cobble(base, seed, x, y, n);
    }

    // ---------------------------------------------------------------- plants, hay, grass

    private static int hay(int base, int seed, int part, int x, int y, double n) {
        if (part == END) {
            double h = hash01(seed, x, y);
            return shade(base, h > .75 ? 1.16 : h < .2 ? .72 : h < .45 ? .9 : 1);
        }
        // the side: straws running along the bale, two bindings across it
        if (y == 2 || y == 3 || y == 12 || y == 13) {
            int band = mix(base, 0x7a3418, .62);
            return shade(band, (y == 2 || y == 12 ? 1.1 : .86) * ((x & 1) == 0 ? 1 : .92));
        }
        double straw = hash01(seed, x, 0);
        return shade(base, (straw > .7 ? 1.12 : straw > .28 ? 1.0 : .8) + .04 * n);
    }

    private static int plant(String name, int base, int seed, int x, int y, double n) {
        boolean stem = hash01(seed, x, 0) > .5;
        int start = (int) (hash01(seed, x, 1) * 7);
        int bloom = bloom(name);
        if (stem && y >= start) {
            if (bloom >= 0 && y <= start + 2 && !name.contains("SAPLING") && !name.contains("FERN") && !name.contains("GRASS"))
                return shade(bloom, y == start ? 1.12 : 1);
            return shade(base, (x & 1) == 0 ? 1.08 : .96);
        }
        return shade(base, .6 + .06 * n);
    }

    private static int grass(int base, int seed, int part, int x, int y, double n, double s) {
        int dirt = 0x86603f;
        if (part == TOP) {
            double g = .6 * smooth(seed, x, y, 4) + .55 * n;
            return shade(base, g > .5 ? 1.1 : g > -.1 ? 1.0 : g > -.55 ? .88 : .76);
        }
        if (part == BOTTOM) return dirtTexel(dirt, seed, x, y, n);
        // side: dirt with a jagged band of the top colour, a few strands hanging lower
        int depth = 2 + (int) (hash01(seed, x, 1) * 3);
        if (hash01(seed, x, 2) > .82) depth += 2;
        if (y < depth) return shade(base, (y == depth - 1 ? .8 : 1) + .06 * n);
        return dirtTexel(dirt, seed, x, y, n);
    }

    private static int dirtTexel(int dirt, int seed, int x, int y, double n) {
        double clod = .7 * smooth(seed ^ 0x9e, x, y, 2) + .45 * n;
        return shade(dirt, clod > .55 ? 1.12 : clod > -.1 ? 1.0 : clod > -.55 ? .88 : .76);
    }

    // ---------------------------------------------------------------- lights

    private static int glow(String n, int base, int seed, int part, int x, int y, double nz) {
        boolean soul = n.startsWith("SOUL_");
        int hot = soul ? 0xa8f0f4 : 0xffe28c, warm = soul ? 0x48b4cc : 0xf0a040, iron = 0x3a3a42;
        if (n.contains("LANTERN") && !n.equals("SEA_LANTERN")) {
            // block space: the lantern stands in the middle, x 5..10, rows 7..15
            if (part != SIDE) return x >= 6 && x <= 9 && y >= 6 && y <= 9 ? hot : iron;
            if (y == 7 || y == 8 || y == 15 || x <= 5 || x >= 10) return y == 7 ? 0x5a5a64 : iron;
            return Math.abs(x - 7.5) < 1.2 && y >= 10 && y <= 13 ? 0xfff6d0 : (y == 9 || y == 14 ? warm : hot);
        }
        if (n.endsWith("TORCH")) {
            if (part == TOP) return hot;
            boolean redstone = n.startsWith("REDSTONE");
            if (y <= 8) return y <= 6 ? (redstone ? 0xff3020 : soul ? hot : 0xfff0b0) : (redstone ? 0xb01810 : warm);
            return shade(0x6c5030, (x & 1) == 0 ? 1.06 : .9);
        }
        if (n.equals("END_ROD")) return x >= 7 && x <= 8 ? 0xfcf4ec : 0xd8d0e0;
        if (n.equals("REDSTONE_LAMP")) {
            double c = .7 * smooth(seed, x, y, 4) + .4 * nz;
            return shade(base, c > .3 ? 1.2 : c < -.3 ? .7 : 1);
        }
        // glowstone, shroomlight, sea lantern, froglights: bright cells with darker seams
        int bright = n.equals("GLOWSTONE") ? 0xfff0b0 : mix(base, 0xffffff, .45);
        int middle = n.equals("GLOWSTONE") ? 0xe8b45c : shade(base, 1.08);
        int dark = n.equals("GLOWSTONE") ? 0x9c6a30 : shade(base, .72);
        double c = .7 * smooth(seed, x, y, 2) + .45 * nz;
        return c > .35 ? bright : c < -.35 ? dark : middle;
    }

    // ---------------------------------------------------------------- overlays

    /** Ore: three or four clusters of mineral, each with a dark rim and a light texel, over the stone already drawn. */
    private static void ore(int[] px, String name, int seed) {
        int mineral = speck(name);
        boolean[] in = new boolean[SIZE * SIZE];
        int clusters = name.contains("DIAMOND") || name.contains("EMERALD") ? 3 : 4;
        for (int k = 0; k < clusters; k++) {
            // spread the clusters over the four quarters, jittered
            double cx = (k % 2) * 8 + 2 + 4.5 * hash01(seed, k, 1), cy = (k / 2 % 2) * 8 + 2 + 4.5 * hash01(seed, k, 2);
            if (clusters == 3 && k == 2) { cx = 4 + 8 * hash01(seed, k, 3); cy = 10 + 2 * hash01(seed, k, 4); }
            double r = 1.5 + 1.0 * hash01(seed, k, 5);
            for (int y = 1; y < SIZE - 1; y++) for (int x = 1; x < SIZE - 1; x++) {
                double d = Math.hypot(x + .5 - cx, (y + .5 - cy) * (1 + .5 * hash01(seed, k, 6))) + .7 * noise(seed ^ k, x, y);
                if (d < r) in[y * SIZE + x] = true;
            }
        }
        int[] out = px.clone();
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
            int i = y * SIZE + x;
            if (in[i]) {
                boolean litEdge = !at(in, x - 1, y) || !at(in, x, y - 1);
                boolean darkEdge = !at(in, x + 1, y) || !at(in, x, y + 1);
                out[i] = litEdge && !darkEdge ? mix(mineral, 0xffffff, .4) : darkEdge && !litEdge ? shade(mineral, .72) : mineral;
            } else if (at(in, x - 1, y) || at(in, x + 1, y) || at(in, x, y - 1) || at(in, x, y + 1)) {
                out[i] = shade(px[i], .55); // the rim round the mineral
            }
        }
        System.arraycopy(out, 0, px, 0, px.length);
    }

    private static boolean at(boolean[] mask, int x, int y) {
        return x >= 0 && y >= 0 && x < SIZE && y < SIZE && mask[y * SIZE + x];
    }

    /** Mossy blocks: green patches with a darker edge over the stone. */
    private static void moss(int[] px, int seed) {
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
            double m = .8 * smooth(seed ^ 0x33, x, y, 4) + .35 * noise(seed ^ 0x34, x, y) - (y > 10 ? .25 : 0);
            int i = y * SIZE + x;
            if (m > .3) px[i] = shade(0x5c7a30, m > .65 ? 1.14 : 1);
            else if (m > .15) px[i] = mix(shade(px[i], .8), 0x40582a, .4);
        }
    }

    /** Cracked blocks: two thin dark cracks running down. */
    private static void cracks(int[] px, int seed) {
        for (int c = 0; c < 2; c++) {
            int x = 3 + (int) (hash01(seed, c, 7) * 10);
            for (int y = (int) (hash01(seed, c, 8) * 5); y < SIZE; y++) {
                double step = hash01(seed, c, 20 + y);
                x = Math.clamp(x + (step < .3 ? -1 : step > .7 ? 1 : 0), 1, 14);
                px[y * SIZE + x] = shade(px[y * SIZE + x], .45);
                px[y * SIZE + x + 1] = shade(px[y * SIZE + x + 1], .8);
            }
        }
    }

    // ---------------------------------------------------------------- small helpers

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
