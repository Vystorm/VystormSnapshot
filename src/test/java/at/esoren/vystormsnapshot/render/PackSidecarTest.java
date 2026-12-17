package at.esoren.vystormsnapshot.render;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for the sidecar file in {@link PackSidecar}. Any thread. */
class PackSidecarTest {
    @Test
    void givenWrittenSource_whenReadBack_thenSameContents(@TempDir Path dir) throws Exception {
        PackSidecar.Source source = new PackSidecar.Source("26.2", "jar", "zip", null, "2026-12-16", 12);
        Path side = dir.resolve("textures.source.json");
        Files.writeString(side, PackSidecar.sourceJson(source), StandardCharsets.UTF_8);
        assertEquals(source, PackSidecar.readSource(side));
        assertEquals(PackSidecar.CONTENTS, PackSidecar.readSource(side).contents());
    }

    @Test
    void givenMissingOrBrokenFile_whenRead_thenNull(@TempDir Path dir) throws Exception {
        assertNull(PackSidecar.readSource(dir.resolve("none.json")));
        Path broken = dir.resolve("broken.json");
        Files.writeString(broken, "{ not json", StandardCharsets.UTF_8);
        assertNull(PackSidecar.readSource(broken));
    }
}
