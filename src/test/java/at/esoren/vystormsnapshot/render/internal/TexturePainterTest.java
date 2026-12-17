package at.esoren.vystormsnapshot.render.internal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link TexturePainter} and {@link TextureMath}. Any thread. */
class TexturePainterTest {
    @Test
    void givenAnyPattern_whenPainted_thenSixteenBySixteenOpaqueTexels() {
        for (TexturePattern pattern : TexturePattern.values()) {
            int[] px = TexturePainter.pixels("BLOCK", pattern, TexturePainter.SIDE, 0x808080);
            assertEquals(TexturePainter.SIZE * TexturePainter.SIZE, px.length, pattern.name());
            for (int texel : px) assertEquals(0xff, texel >>> 24, pattern.name());
        }
    }

    @Test
    void givenSameNameAndPart_whenPaintedTwice_thenIdentical() {
        assertArrayEquals(TexturePainter.pixels("OAK_LOG", TexturePattern.LOG, TexturePainter.BARK, 0x6a5030),
                TexturePainter.pixels("OAK_LOG", TexturePattern.LOG, TexturePainter.BARK, 0x6a5030));
    }

    @Test
    void givenSeedAndPoint_whenHashed_thenInUnitRangeAndRepeatable() {
        for (int x = 0; x < 16; x++) {
            double h = TextureMath.hash01(42, x, 3);
            assertTrue(h >= 0 && h < 1);
            assertEquals(h, TextureMath.hash01(42, x, 3));
        }
    }

    @Test
    void givenColour_whenShadedOrMixed_thenChannelsClampedAndBlended() {
        assertEquals(0xffffff, TextureMath.shade(0x808080, 3));
        assertEquals(0x404040, TextureMath.shade(0x808080, .5));
        assertEquals(0x000000, TextureMath.mix(0x000000, 0xffffff, 0));
        assertEquals(0xffffff, TextureMath.mix(0x000000, 0xffffff, 1));
    }
}
