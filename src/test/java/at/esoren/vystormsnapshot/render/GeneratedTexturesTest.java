package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.render.internal.TexturePainter;
import at.esoren.vystormsnapshot.render.internal.TexturePattern;
import at.esoren.vystormsnapshot.render.internal.TextureRules;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Snapshot's own generated block textures (1.25.0). Any thread. */
class GeneratedTexturesTest {
    @TempDir Path temp;

    @Test void blockNamesPickTheirPattern() {
        Map<String, TexturePattern> expected = new LinkedHashMap<>();
        expected.put("STONE", TexturePattern.STONE);
        expected.put("COBBLESTONE", TexturePattern.COBBLE);
        expected.put("MOSSY_COBBLESTONE", TexturePattern.COBBLE);
        expected.put("DIAMOND_ORE", TexturePattern.ORE);
        expected.put("DEEPSLATE_IRON_ORE", TexturePattern.ORE);
        expected.put("OAK_PLANKS", TexturePattern.PLANKS);
        expected.put("SPRUCE_STAIRS", TexturePattern.PLANKS);
        expected.put("CRAFTING_TABLE", TexturePattern.CRAFTING_TABLE);
        expected.put("OAK_LOG", TexturePattern.LOG);
        expected.put("STRIPPED_BIRCH_WOOD", TexturePattern.LOG);
        expected.put("OAK_LEAVES", TexturePattern.LEAVES);
        expected.put("BRICKS", TexturePattern.BRICK);
        expected.put("STONE_BRICKS", TexturePattern.STONE_BRICKS);
        expected.put("DEEPSLATE_TILES", TexturePattern.TILES);
        expected.put("SAND", TexturePattern.SAND);
        expected.put("GRAVEL", TexturePattern.GRAVEL);
        expected.put("GRASS_BLOCK", TexturePattern.GRASS);
        expected.put("DIRT", TexturePattern.DIRT);
        expected.put("CRIMSON_NYLIUM", TexturePattern.DIRT);
        expected.put("RED_WOOL", TexturePattern.WOOL);
        expected.put("WHITE_CONCRETE", TexturePattern.CONCRETE);
        expected.put("RED_BED", TexturePattern.CONCRETE);
        expected.put("BEDROCK", TexturePattern.STONE);
        expected.put("LIGHT_BLUE_STAINED_GLASS", TexturePattern.GLASS);
        expected.put("WATER", TexturePattern.WATER);
        expected.put("LAVA", TexturePattern.LAVA);
        expected.put("PACKED_ICE", TexturePattern.ICE);
        expected.put("DEEPSLATE", TexturePattern.DEEPSLATE);
        expected.put("COBBLED_DEEPSLATE", TexturePattern.COBBLE);
        expected.put("POLISHED_DEEPSLATE", TexturePattern.POLISHED);
        expected.put("SANDSTONE", TexturePattern.SANDSTONE);
        expected.put("SMOOTH_SANDSTONE", TexturePattern.POLISHED);
        expected.put("BONE_BLOCK", TexturePattern.LAYERS);
        expected.put("HAY_BLOCK", TexturePattern.HAY);
        expected.put("LANTERN", TexturePattern.LIGHT);
        expected.put("WALL_TORCH", TexturePattern.LIGHT);
        expected.put("GLOWSTONE", TexturePattern.LIGHT);
        expected.put("JACK_O_LANTERN", TexturePattern.STONE);
        expected.put("BOOKSHELF", TexturePattern.BOOKSHELF);
        expected.put("FURNACE", TexturePattern.FURNACE);
        expected.put("CHEST", TexturePattern.CHEST);
        expected.put("OAK_DOOR", TexturePattern.DOOR);
        expected.put("IRON_TRAPDOOR", TexturePattern.TRAPDOOR);
        expected.put("POPPY", TexturePattern.PLANT);
        expected.put("WHEAT", TexturePattern.PLANT);
        expected.put("OAK_SAPLING", TexturePattern.PLANT);
        expected.put("BROWN_MUSHROOM_BLOCK", TexturePattern.STONE);
        expected.put("MOSSY_STONE_BRICKS", TexturePattern.STONE_BRICKS);
        expected.put("IRON_BLOCK", TexturePattern.METAL);
        expected.put("RAW_IRON_BLOCK", TexturePattern.STONE);
        expected.put("SMOOTH_STONE", TexturePattern.POLISHED);
        expected.put("minecraft:oak_planks", TexturePattern.PLANKS);
        expected.forEach((name, pattern) -> assertEquals(pattern, TextureRules.pattern(name.replace("minecraft:", "")), name));
    }

    @Test void texturesAreDeterministicAndHaveStructure() {
        int stone = 0x707070;
        for (TexturePattern pattern : TexturePattern.values()) {
            int[] a = TexturePainter.pixels("BLOCK", pattern, 1, stone), b = TexturePainter.pixels("BLOCK", pattern, 1, stone);
            assertArrayEquals(a, b, pattern + " is the same every time");
            assertEquals(256, a.length);
            Set<Integer> colours = new HashSet<>();
            for (int argb : a) {
                assertEquals(0xff, argb >>> 24, pattern + " is opaque");
                colours.add(argb);
            }
            assertTrue(colours.size() >= 3, pattern + " is not a flat colour: " + colours.size());
        }
        assertFalse(Arrays.equals(TexturePainter.pixels("OAK_PLANKS", TexturePattern.PLANKS, 1, stone),
                TexturePainter.pixels("SPRUCE_PLANKS", TexturePattern.PLANKS, 1, stone)), "seeded by name");
    }

    @Test void texelsStayNearTheMapColour() {
        GeneratedTextures generated = new GeneratedTextures();
        int base = 0x8f7748; // a wood colour
        double r = 0, g = 0, b = 0;
        int n = 0;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int rgb = generated.sample("OAK_PLANKS", "Y", BlockFace.SOUTH, (x + .5) / 16, 1 - (y + .5) / 16, 1, base, 0);
            r += rgb >> 16 & 255; g += rgb >> 8 & 255; b += rgb & 255; n++;
        }
        assertEquals(base >> 16 & 255, r / n, 20);
        assertEquals(base >> 8 & 255, g / n, 20);
        assertEquals(base & 255, b / n, 20);
        assertEquals(0, generated.sample("GLASS", "Y", BlockFace.UP, .5, 1, .5, 0, 0), "no map colour: looked through as before");
    }

    @Test void logsShowRingsOnTheirEndsAndBarkAlongTheirLength() {
        GeneratedTextures generated = new GeneratedTextures();
        int base = 0x6b5a3a;
        // standing log: top is the ring face (lighter wood), sides are bark
        int top = generated.sample("OAK_LOG", "Y", BlockFace.UP, .5, 1, .5, base, 0);
        int side = generated.sample("OAK_LOG", "Y", BlockFace.SOUTH, .5, .5, 1, base, 0);
        assertNotEquals(top, side);
        // lying along X: the east face is the ring face, the top is bark
        assertEquals(top, generated.sample("OAK_LOG", "X", BlockFace.EAST, 1, .5, .5, base, 0));
        assertEquals(generated.sample("OAK_LOG", "Y", BlockFace.UP, .5, 1, .5, base, 0), generated.sample("OAK_LOG", "Z", BlockFace.SOUTH, .5, .5, 1, base, 0));
    }

    @Test void grassHasAGreenTopAndDirtSides() {
        GeneratedTextures generated = new GeneratedTextures();
        int green = 0x7fb238;
        int top = generated.sample("GRASS_BLOCK", "Y", BlockFace.UP, .5, 1, .5, green, 0);
        int lowSide = generated.sample("GRASS_BLOCK", "Y", BlockFace.SOUTH, .5, .1, 1, green, 0);
        assertTrue((top >> 8 & 255) > (top >> 16 & 255), "top is green");
        assertTrue((lowSide >> 16 & 255) > (lowSide >> 8 & 255), "the lower side is brown dirt");
    }

    @Test void aPackComesFirstAndGeneratedTexturesFillTheRest() throws Exception {
        Path pack = temp.resolve("pack.zip");
        BufferedImage red = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        red.setRGB(0, 0, 0xffff0000);
        var png = new ByteArrayOutputStream();
        ImageIO.write(red, "png", png);
        try (var zip = new ZipOutputStream(Files.newOutputStream(pack))) {
            entry(zip, "textures/block/red.png", png.toByteArray());
            entry(zip, "models/block/stone.json", """
                {"textures":{"all":"block/red"},"elements":[{"faces":{"north":{"texture":"#all"},"south":{"texture":"#all"},"east":{"texture":"#all"},"west":{"texture":"#all"},"up":{"texture":"#all"},"down":{"texture":"#all"}}}]}
                """.getBytes(StandardCharsets.UTF_8));
        }
        GeneratedTextures own = new GeneratedTextures();
        BlockTextures textures = BlockTextures.load(pack).withGenerated(own);
        assertEquals(0xff0000, textures.sample("minecraft:stone", BlockFace.SOUTH, .5, .5, 1, 0x707070), "the pack's texture");
        int filled = textures.sample("minecraft:oak_planks", BlockFace.SOUTH, .5, .5, 1, 0x8f7748);
        assertEquals(own.sample("minecraft:oak_planks", "Y", BlockFace.SOUTH, .5, .5, 1, 0x8f7748, 0), filled, "a block the pack lacks is generated");
        assertEquals(0x8f7748, BlockTextures.load(pack).sample("minecraft:oak_planks", BlockFace.SOUTH, .5, .5, 1, 0x8f7748), "off: the map colour");
        BlockTextures none = BlockTextures.EMPTY.withGenerated(own);
        assertTrue(none.generated());
        assertEquals(0, none.size());
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 16; i++) seen.add(none.sample("minecraft:cobblestone", BlockFace.UP, (i + .5) / 16, 1, .3, 0x707070));
        assertTrue(seen.size() > 2, "generated without a pack: " + seen);
        assertEquals(0x707070, BlockTextures.EMPTY.sample("minecraft:cobblestone", BlockFace.UP, .3, 1, .3, 0x707070));
    }

    @Test void distantSamplesAreFilteredNotNoisy() {
        GeneratedTextures generated = new GeneratedTextures();
        int base = 0x707070;
        Set<Integer> far = new HashSet<>();
        for (int i = 0; i < 16; i++) far.add(generated.sample("STONE", "Y", BlockFace.UP, (i + .5) / 16, 1, .5, base, 64));
        Set<Integer> near = new HashSet<>();
        for (int i = 0; i < 16; i++) near.add(generated.sample("STONE", "Y", BlockFace.UP, (i + .5) / 16, 1, .5, base, 0));
        assertTrue(far.size() < near.size(), "a block far away is averaged: " + far.size() + " vs " + near.size());
    }

    @Test void stoneIsBrighterThanItsMapColourAndDeepslateClearlyDarker() {
        int stone = average(TexturePainter.pixels("STONE", TexturePattern.STONE, 1, 0x707070));
        int deepslate = average(TexturePainter.pixels("DEEPSLATE", TexturePattern.DEEPSLATE, 4, 0x646464));
        assertTrue((stone & 255) > 0x70 + 10, "stone brighter than the map colour: " + Integer.toHexString(stone));
        assertTrue((deepslate & 255) < (stone & 255) * .75, "deepslate clearly darker: " + Integer.toHexString(deepslate) + " vs " + Integer.toHexString(stone));
    }

    @Test void oresShowMineralClustersWithADarkRim() {
        int[] px = TexturePainter.pixels("DIAMOND_ORE", TexturePattern.ORE, 1, 0x707070);
        int mineral = 0, rim = 0;
        for (int argb : px) {
            int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
            if (b > r + 40 && g > r + 40) mineral++;
            else if (r < 0x68 && Math.abs(r - b) < 12) rim++;
        }
        assertTrue(mineral >= 12, "cyan mineral texels: " + mineral);
        assertTrue(rim >= 12, "dark rim texels: " + rim);
    }

    @Test void furnaceFrontOnlyOnTheFacingSideAndLightsGlow() {
        GeneratedTextures generated = new GeneratedTextures();
        int base = 0x707070;
        // the opening in the front is near black; the side has none
        int front = generated.sample("FURNACE", "Y", BlockFace.SOUTH, false, BlockFace.SOUTH, .5, 1 - 11.5 / 16, 1, base, 0);
        int side = generated.sample("FURNACE", "Y", BlockFace.SOUTH, false, BlockFace.EAST, 1, 1 - 11.5 / 16, .5, base, 0);
        int lit = generated.sample("FURNACE", "Y", BlockFace.SOUTH, true, BlockFace.SOUTH, .5, 1 - 12.5 / 16, 1, base, 0);
        assertTrue((front & 255) < 0x30, Integer.toHexString(front));
        assertTrue((side & 255) > 0x40, Integer.toHexString(side));
        assertTrue((lit >> 16 & 255) > (lit & 255) + 80, "a burning furnace shows fire: " + Integer.toHexString(lit));
        assertTrue(TextureRules.glows("LANTERN"));
        assertTrue(TextureRules.glows("GLOWSTONE"));
        assertTrue(GeneratedTextures.glows(org.bukkit.Material.WALL_TORCH));
        assertFalse(TextureRules.glows("STONE"));
        assertFalse(TextureRules.glows("REDSTONE_TORCH"));
    }

    @Test void everyBlockTextureIsQuickToMake() {
        List<String> names = new ArrayList<>();
        for (org.bukkit.Material m : org.bukkit.Material.values()) if (!m.name().startsWith("LEGACY_")) names.add(m.name());
        long start = System.nanoTime();
        int made = 0;
        for (String name : names) {
            TexturePattern pattern = TextureRules.pattern(name);
            for (int part = 0; part <= 2; part++) {
                TexturePainter.pixels(name, pattern, part, 0x8a7a6a);
                made++;
            }
        }
        double ms = (System.nanoTime() - start) / 1e6;
        System.out.println("generated " + made + " textures for " + names.size() + " blocks in " + Math.round(ms) + " ms");
        // a photo needs a few dozen; all of them at once must still stay well under a second
        assertTrue(ms < 1000, ms + " ms");
    }

    private static int average(int[] px) {
        long r = 0, g = 0, b = 0;
        for (int argb : px) { r += argb >> 16 & 255; g += argb >> 8 & 255; b += argb & 255; }
        return (int) (r / px.length) << 16 | (int) (g / px.length) << 8 | (int) (b / px.length);
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws java.io.IOException {
        zip.putNextEntry(new ZipEntry("assets/minecraft/" + name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
