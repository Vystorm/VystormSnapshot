package at.esoren.vystormsnapshot.render.internal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Unit tests for the block name rules in {@link TextureRules}. Any thread. */
class TextureRulesTest {
    @Test
    void givenLogOrHay_whenAxialChecked_thenTrue() {
        assertTrue(TextureRules.axial(TexturePattern.LOG, "OAK_LOG"));
        assertTrue(TextureRules.axial(TexturePattern.HAY, "HAY_BLOCK"));
        assertTrue(TextureRules.axial(TexturePattern.LAYERS, "BASALT"));
        assertFalse(TextureRules.axial(TexturePattern.LAYERS, "SNOW_BLOCK"));
        assertFalse(TextureRules.axial(TexturePattern.STONE, "STONE"));
    }

    @Test
    void givenGrassOrStone_whenSidedChecked_thenOnlyGrassHasOwnTop() {
        assertTrue(TextureRules.sided(TexturePattern.GRASS));
        assertFalse(TextureRules.sided(TexturePattern.STONE));
    }

    @Test
    void givenLowerCaseName_whenPatternPicked_thenSameAsUpperCase() {
        assertEquals(TextureRules.pattern("OAK_PLANKS"), TextureRules.pattern("oak_planks"));
        assertEquals(TexturePattern.GLASS, TextureRules.pattern("white_stained_glass"));
    }

    @Test
    void givenRedstoneTorchOrLava_whenGlowChecked_thenOnlyLavaGlows() {
        assertTrue(TextureRules.glows("lava"));
        assertFalse(TextureRules.glows("REDSTONE_TORCH"));
    }

    @Test
    void givenOreNames_whenSpeckColoured_thenMineralColourOrDefault() {
        assertEquals(0x5ee6e0, TextureRules.speck("DIAMOND_ORE"));
        assertEquals(0xe0e0e0, TextureRules.speck("UNKNOWN_ORE"));
        assertEquals(-1, TextureRules.bloom("FERN"));
        assertEquals(0xd02a24, TextureRules.bloom("POPPY"));
    }
}
