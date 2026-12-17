package at.esoren.vystormsnapshot.render.internal;

import java.util.Locale;

/**
 * Name rules of the generated block textures: which procedural pattern a block gets, which faces share a texture, which
 * blocks glow, and the ore and flower colours. Pure string rules, no server access. Any thread. Internal, not API.
 */
public final class TextureRules {
    private TextureRules() {}

    /** Patterns that lie in a direction (logs, hay, deepslate, bone blocks, basalt): ends and bark differ. */
    public static boolean axial(TexturePattern pattern, String n) {
        return pattern == TexturePattern.LOG || pattern == TexturePattern.HAY || pattern == TexturePattern.DEEPSLATE
                || pattern == TexturePattern.LAYERS && (n.equals("BONE_BLOCK") || n.equals("BASALT") || n.equals("POLISHED_BASALT"));
    }

    /** Patterns with their own top and bottom. */
    public static boolean sided(TexturePattern pattern) {
        return switch (pattern) {
            case GRASS, LAYERS, SANDSTONE, BOOKSHELF, CRAFTING_TABLE, FURNACE, CHEST, LIGHT -> true;
            default -> false;
        };
    }

    /** The pattern for a block name. Order matters: the first matching rule wins. */
    public static TexturePattern pattern(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        if (n.contains("GLASS")) return TexturePattern.GLASS;
        if (n.endsWith("_ORE") || n.equals("ANCIENT_DEBRIS") || n.equals("GILDED_BLACKSTONE")) return TexturePattern.ORE;
        if (light(n)) return TexturePattern.LIGHT;
        if (n.endsWith("_TRAPDOOR")) return TexturePattern.TRAPDOOR;
        if (n.endsWith("_DOOR")) return TexturePattern.DOOR;
        if (n.equals("BOOKSHELF")) return TexturePattern.BOOKSHELF;
        if (n.equals("CRAFTING_TABLE")) return TexturePattern.CRAFTING_TABLE;
        if (n.equals("FURNACE") || n.equals("BLAST_FURNACE") || n.equals("SMOKER")) return TexturePattern.FURNACE;
        if (n.equals("CHEST") || n.equals("TRAPPED_CHEST")) return TexturePattern.CHEST;
        if (n.equals("HAY_BLOCK")) return TexturePattern.HAY;
        if (plant(n)) return TexturePattern.PLANT;
        if (n.contains("LEAVES") || n.contains("WART_BLOCK") || n.equals("AZALEA") || n.equals("FLOWERING_AZALEA") || n.startsWith("MOSS_")
                || n.startsWith("PALE_MOSS_")) return TexturePattern.LEAVES;
        if (n.contains("NYLIUM")) return TexturePattern.DIRT;
        if (n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM") || n.endsWith("_HYPHAE") || n.equals("BAMBOO_BLOCK")
                || n.equals("STRIPPED_BAMBOO_BLOCK") || n.equals("MUSHROOM_STEM")) return TexturePattern.LOG;
        if (n.contains("PLANKS") || n.contains("BAMBOO_MOSAIC") || wooden(n)) return TexturePattern.PLANKS;
        if (n.equals("GRASS_BLOCK") || n.equals("MYCELIUM") || n.equals("PODZOL") || n.equals("DIRT_PATH")) return TexturePattern.GRASS;
        if (n.contains("TILES") || n.startsWith("CUT_") || n.contains("_CUT_") || n.contains("CHISELED")) return TexturePattern.TILES;
        if (n.contains("BRICK")) {
            return n.startsWith("BRICK") || n.equals("BRICKS") || n.contains("MUD_BRICK") ? TexturePattern.BRICK : TexturePattern.STONE_BRICKS;
        }
        if (n.contains("COBBLE")) return TexturePattern.COBBLE;
        if (n.contains("WATER") || n.equals("BUBBLE_COLUMN") || n.equals("KELP_PLANT") || n.equals("SEAGRASS")) return TexturePattern.WATER;
        if (n.contains("LAVA") || n.equals("MAGMA_BLOCK")) return TexturePattern.LAVA;
        if (n.contains("ICE")) return TexturePattern.ICE;
        if (n.equals("DEEPSLATE") || n.equals("INFESTED_DEEPSLATE") || n.equals("REINFORCED_DEEPSLATE")) return TexturePattern.DEEPSLATE;
        if (n.contains("SANDSTONE") && !n.startsWith("SMOOTH_")) return TexturePattern.SANDSTONE;
        if (n.equals("BASALT") || n.equals("SMOOTH_BASALT") || n.equals("POLISHED_BASALT") || n.equals("DRIPSTONE_BLOCK")
                || n.equals("BONE_BLOCK") || n.contains("CHAIN")) return TexturePattern.LAYERS;
        if (n.contains("GRAVEL")) return TexturePattern.GRAVEL;
        if (n.startsWith("SMOOTH_SANDSTONE") || n.startsWith("SMOOTH_RED_SANDSTONE")) return TexturePattern.POLISHED;
        if (n.contains("SAND") || n.contains("POWDER") || n.contains("SNOW") || n.equals("SOUL_SOIL") || n.equals("CLAY")) return TexturePattern.SAND;
        if (n.contains("DIRT") || n.contains("MUD") || n.equals("FARMLAND") || n.equals("SOUL_SAND")) return TexturePattern.DIRT;
        if (n.contains("WOOL") || n.contains("CARPET")) return TexturePattern.WOOL;
        if (n.contains("CONCRETE") || n.contains("TERRACOTTA") || n.contains("SHULKER") || n.endsWith("_BED")) return TexturePattern.CONCRETE;
        if (metal(n)) return TexturePattern.METAL;
        if (n.contains("QUARTZ") || n.contains("PURPUR") || n.startsWith("SMOOTH_") || n.startsWith("POLISHED_") || n.contains("PRISMARINE")
                || n.equals("OBSIDIAN") || n.equals("CRYING_OBSIDIAN")) return TexturePattern.POLISHED;
        return TexturePattern.STONE;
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

    public static boolean glows(String name) {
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
}
