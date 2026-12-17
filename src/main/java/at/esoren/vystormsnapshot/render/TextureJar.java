package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.render.VanillaTextures.Failure;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Picks the wanted files out of the Minecraft client jar (block textures, block models, blockstates, the mob textures
 * photos use) into a new zip in memory, with size caps per file and in total. Runs on the download thread; any thread.
 */
final class TextureJar {
    private TextureJar() {}

    /** One file inside the jar; block textures are a few KB each. */
    static final int MAX_ENTRY_BYTES = 2 * 1024 * 1024;
    static final long MAX_ZIP_BYTES = 64L * 1024 * 1024;
    static final String TEXTURES = "assets/minecraft/textures/block/", MODELS = "assets/minecraft/models/block/",
            STATES = "assets/minecraft/blockstates/", ENTITY = "assets/minecraft/textures/entity/";

    /** Summarizes files extracted from the download. Any thread. */
    record Extracted(byte[] zip, int entries, int textures) {}

    /** Only textures/block, models/block, blockstates and the mob textures photos use; every other name (and any odd path) is left out. */
    static boolean wanted(String name) {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":") || name.endsWith("/")) return false;
        for (String part : name.split("/", -1)) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return (name.startsWith(TEXTURES) && (name.endsWith(".png") || name.endsWith(".png.mcmeta")))
                || (name.startsWith(MODELS) && name.endsWith(".json"))
                || (name.startsWith(STATES) && name.endsWith(".json"))
                || (name.startsWith(ENTITY) && MobLook.wantedEntityTexture(name.substring(ENTITY.length())));
    }

    static Extracted extract(Path jar) throws Failure {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(8 * 1024 * 1024);
        int entries = 0, textures = 0;
        long total = 0;
        Set<String> seen = new HashSet<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(jar)); ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                String name = entry.getName();
                if (entry.isDirectory() || !wanted(name) || !seen.add(name)) continue;
                byte[] data = in.readNBytes(MAX_ENTRY_BYTES + 1);
                if (data.length > MAX_ENTRY_BYTES) continue;
                total += data.length;
                if (total > MAX_ZIP_BYTES) throw new Failure(false, "the client jar holds more than " + VanillaTextures.mb(MAX_ZIP_BYTES) + " of block files");
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(entry.getTime());
                out.putNextEntry(copy);
                out.write(data);
                out.closeEntry();
                entries++;
                if (name.startsWith(TEXTURES) && name.endsWith(".png")) textures++;
            }
        } catch (IOException | IllegalArgumentException broken) {
            throw new Failure(true, "the client jar could not be unpacked (" + broken.getMessage() + ")");
        }
        if (textures == 0) throw new Failure(false, "the client jar has no block textures in " + TEXTURES);
        return new Extracted(bytes.toByteArray(), entries, textures);
    }
}
