package at.esoren.vystormsnapshot.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The sidecar file {@code textures.source.json} that marks a textures.zip as the plugin's own download: its contents,
 * reading and writing. Any thread.
 */
final class PackSidecar {
    private PackSidecar() {}

    /**
     * Contents of the sidecar file. {@code replaces} is the previous zip's SHA-1 while a new one is being written.
     * {@code contents} is {@link #CONTENTS} for a zip with mob textures (1.26.0); an older zip of ours (0) is made again once.
     * Any thread.
     */
    record Source(String version, String jarSha1, String zipSha1, String replaces, String date, int entries, int contents) {
        Source(String version, String jarSha1, String zipSha1, String replaces, String date, int entries) {
            this(version, jarSha1, zipSha1, replaces, date, entries, CONTENTS);
        }
    }

    /** What a zip written by this version holds: 2 = block files and mob textures. */
    static final int CONTENTS = 2;

    static Source readSource(Path side) {
        if (!Files.isRegularFile(side)) return null;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(side, StandardCharsets.UTF_8)).getAsJsonObject();
            String version = string(json, "version"), zip = string(json, "zip-sha1");
            if (version == null || zip == null) return null;
            int entries = json.has("entries") ? json.get("entries").getAsInt() : 0;
            int contents = json.has("contents") ? json.get("contents").getAsInt() : 0;
            return new Source(version, string(json, "sha1"), zip, string(json, "replaces"), string(json, "date"), entries, contents);
        } catch (IOException | RuntimeException broken) {
            return null;
        }
    }

    static String sourceJson(Source source) {
        JsonObject json = new JsonObject();
        json.addProperty("source", "downloaded from Mojang");
        json.addProperty("version", source.version());
        json.addProperty("sha1", source.jarSha1());
        json.addProperty("zip-sha1", source.zipSha1());
        if (source.replaces() != null) json.addProperty("replaces", source.replaces());
        json.addProperty("date", source.date());
        json.addProperty("entries", source.entries());
        json.addProperty("contents", source.contents());
        json.addProperty("note", "Written by Vystorm Snapshot. While this file is here and matches textures.zip, the plugin may replace that zip"
                + " when the server's Minecraft version changes. Delete this file to keep the zip as your own.");
        return new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json) + "\n";
    }

    static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || !value.isJsonPrimitive() ? null : value.getAsString();
    }
}
