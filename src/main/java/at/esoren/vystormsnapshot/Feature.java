package at.esoren.vystormsnapshot;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Every feature of the plugin with its on/off key in config.yml. All are on by default, so a config written before a
 * key existed behaves as before. The exceptions are {@link #VANILLA_TEXTURES} (it downloads from Mojang and stays off
 * until the server owner turns it on) and {@link #PUBLIC_RESULTS} (a chat line for everyone). The description shown in {@code /vadmin features} is the language key
 * {@code switches.<id>} (see {@link #description()}). Keys that existed before 1.19.0 keep their names.
 * Server thread only. Internal, not API.
 */
public enum Feature {
    /** Master switch: no photo is taken, no menu opens, commands except reload are off; photos already taken keep showing. */
    CAMERA("camera.enabled"),
    /** Older key that keeps its name; declared as a feature. */
    CRAFTABLE("camera.craftable"),
    FILM("film-cost.enabled"),
    SAVED_PHOTOS("saved-photos.enabled"),
    BIG_PHOTOS("big-photos.enabled"),
    /** 1.23.0: finer photo qualities. Off: every photo in normal quality, as before. */
    PHOTO_QUALITY("photo-quality.enabled"),
    CAMERA_MENU("camera-menu.enabled"),
    /** Older key that keeps its name; declared as a feature. */
    MENU_KEY("camera.menu-key"),
    STYLES("film-styles.enabled"),
    FRAMES("photo-frames.enabled"),
    TIMER("self-timer.enabled"),
    TELEPHOTO("telephoto.enabled"),
    /** Older key that keeps its name; declared as a feature. */
    SELFIE("selfie"),
    FLASH("flash.enabled"),
    SHUTTER_SOUND("camera.shutter-sound"),
    /** Off by default (1.24.3): contest winners go to entrants and subscribers only, no chat line for everyone. */
    PUBLIC_RESULTS("contest.public-results", false),
    /** Older key that keeps its name; declared as a feature. */
    SHOW_LOCATION("show-location"),
    TEXTURES("block-textures.enabled"),
    /** 1.25.0: Snapshot's own generated textures for blocks textures.zip does not cover (all blocks without the file). */
    GENERATED_TEXTURES("rendering.generated-textures"),
    /** Older key that keeps its name; declared as a feature. */
    SKINS("rendering.player-skins"),
    /** 1.26.0: mobs as box models with their entity textures from textures.zip (coloured blocks without them). */
    MOB_MODELS("rendering.mob-models"),
    /** Off by default (1.20.3): fetch the block textures from Mojang; also needs rendering.vanilla-textures.accept-download. */
    VANILLA_TEXTURES("rendering.vanilla-textures.download", false),
    ALBUM("album.enabled"),
    /** 1.28.0: the album as an HTML screen with the real pictures (Core 0.90.0 or newer); off = the menu as before. */
    HTML_ALBUM("album.html-screen"),
    SEARCH("caption-search.enabled"),
    CAPTIONS("captions.enabled"),
    COLLECTIONS("collections.enabled"),
    GALLERY("gallery.enabled"),
    /** Older key that keeps its name; declared as a feature. */
    PRINTS("gallery.prints"),
    POSTCARDS("postcards.enabled"),
    CONTEST("contest.enabled"),
    ADMIN_PHOTOS("admin-photos.enabled"),
    /** Rankings for Vystorm Boards and placeholders (Core 0.67.0 or newer); applies on reload. */
    RANKINGS("rankings.enabled"),
    TUTORIAL("tutorial.enabled");

    /** Internal, not API. */
    public final String path;
    /** The value when config.yml lacks the key. Internal, not API. */
    public final boolean defaultOn;

    Feature(String path) { this(path, true); }

    Feature(String path, boolean defaultOn) {
        this.path = path;
        this.defaultOn = defaultOn;
    }

    /** The features that are off when config.yml says nothing. Internal, not API. */
    public static Set<Feature> offByDefault() {
        Set<Feature> off = EnumSet.noneOf(Feature.class);
        for (Feature feature : values()) if (!feature.defaultOn) off.add(feature);
        return off;
    }

    /** Language key of the one-line description. Internal, not API. */
    public String description() { return "switches." + name().toLowerCase(Locale.ROOT).replace('_', '-'); }

    /** Language key of the readable name shown in {@code /vadmin features}. Internal, not API. */
    public String label() { return "switch-names." + name().toLowerCase(Locale.ROOT).replace('_', '-'); }

    /** The switches as read from a config; a missing key counts as on. Server thread only. Internal, not API. */
    public static final class Switches {
        private final Set<Feature> off = EnumSet.noneOf(Feature.class);

        /** Internal, not API. */
        public static Switches read(ConfigurationSection config) {
            Switches switches = new Switches();
            if (config == null) switches.off.addAll(offByDefault());
            else for (Feature feature : values()) if (!config.getBoolean(feature.path, feature.defaultOn)) switches.off.add(feature);
            return switches;
        }

        /** Every feature at its default, except that the given features are off too. Internal, not API. */
        public static Switches without(Feature... off) {
            Switches switches = new Switches();
            switches.off.addAll(offByDefault());
            switches.off.addAll(List.of(off));
            return switches;
        }

        /** On when its own switch and the master switch are on. Internal, not API. */
        public boolean on(Feature feature) { return !off.contains(feature) && (feature == CAMERA || !off.contains(CAMERA)); }

        /** Internal, not API. */
        public Set<Feature> off() { return off.isEmpty() ? EnumSet.noneOf(Feature.class) : EnumSet.copyOf(off); }

        @Override public boolean equals(Object other) { return other instanceof Switches s && s.off.equals(off); }

        @Override public int hashCode() { return off.hashCode(); }
    }
}
