package at.esoren.vystormsnapshot.render.internal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link MinecraftVersions}. Any thread. */
class MinecraftVersionsTest {
    @Test
    void givenPlainApiVersion_whenPicked_thenApiVersionWins() {
        assertEquals("26.3", MinecraftVersions.pick(" 26.3 ", "26.2-R0.1-SNAPSHOT"));
    }

    @Test
    void givenOddApiVersion_whenPicked_thenBukkitVersionIsParsed() {
        assertEquals("26.2", MinecraftVersions.pick("26.2-pre1", "26.2-R0.1-SNAPSHOT"));
        assertEquals("26.2", MinecraftVersions.pick(null, "26.2-R0.1-SNAPSHOT"));
    }

    @Test
    void givenPurpurBuildVersion_whenParsed_thenLeadingNumbersOnly() {
        assertEquals("26.3", MinecraftVersions.minecraftVersion("26.3.build.2659-alpha"));
    }

    @Test
    void givenBlankVersion_whenParsed_thenNull() {
        assertNull(MinecraftVersions.minecraftVersion(null));
        assertNull(MinecraftVersions.minecraftVersion("  "));
    }
}
