package at.esoren.vystormsnapshot.render.internal;

/** Reads the plain Minecraft version (26.3) from the server API or Bukkit version strings. Pure. Any thread. Internal, not API. */
public final class MinecraftVersions {
    private MinecraftVersions() {}

    /** The game version from the server API when it is a plain version number, else parsed from the Bukkit version. */
    public static String pick(String apiVersion, String bukkitVersion) {
        if (apiVersion != null && apiVersion.trim().matches("[0-9]+(?:[.][0-9]+)+")) return apiVersion.trim();
        return minecraftVersion(bukkitVersion);
    }

    /** The leading numeric version of a Bukkit version ({@code 26.3-R0.1-SNAPSHOT} gives {@code 26.3}); null for none. */
    public static String minecraftVersion(String bukkitVersion) {
        if (bukkitVersion == null || bukkitVersion.isBlank()) return null;
        int dash = bukkitVersion.indexOf('-');
        String head = (dash < 0 ? bukkitVersion : bukkitVersion.substring(0, dash)).trim();
        java.util.regex.Matcher numbers = java.util.regex.Pattern.compile("^\\d+(?:\\.\\d+)*").matcher(head);
        String version = numbers.find() ? numbers.group() : head;
        return version.endsWith(".") ? version.substring(0, version.length() - 1) : version;
    }
}
