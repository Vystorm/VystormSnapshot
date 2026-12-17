package at.esoren.vystormsnapshot.render;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Keyed;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Tameable;

/**
 * Which model and which textures a mob gets in a photo (1.26.0). The textures are the game's own entity textures from
 * the server's textures.zip; their names changed over the game versions, so each one has a list of names to try (the
 * newest first). A mob without a model here, or whose texture the zip lacks, is an {@link EffectCloud} in the photo.
 *
 * <p>Babies use the baby model and the "_baby" textures where the zip has them (Minecraft 26.1 and newer), otherwise
 * the grown-up model at half size.
 * Any thread.
 */
final class MobLook {
    /** Folders below textures/entity/ that photos read (and that the download from Mojang keeps). */
    static final Set<String> FOLDERS = Set.of("cow", "pig", "chicken", "sheep", "zombie", "zombie_villager", "skeleton", "creeper",
            "spider", "horse", "wolf", "cat", "villager", "enderman", "witch", "slime", "phantom", "illager", "iron_golem", "goat", "fox", "bee",
            "frog", "axolotl", "rabbit", "llama", "bear", "panda", "turtle", "squid", "blaze", "ghast", "piglin", "hoglin", "strider", "warden",
            "allay", "sniffer", "camel", "armadillo", "breeze", "wandering_trader");

    /** Mob textures that older game versions keep directly in textures/entity/. */
    static final Set<String> LOOSE = Set.of("chicken.png", "witch.png", "blaze.png", "phantom.png", "phantom_eyes.png", "wandering_trader.png");

    /** True for a path below textures/entity/ that photos may use: a PNG in one of {@link #FOLDERS} (or one of {@link #LOOSE}). */
    static boolean wantedEntityTexture(String path) {
        if (path == null || !path.endsWith(".png") || path.contains("..") || path.contains("\\") || path.startsWith("/")) return false;
        if (LOOSE.contains(path)) return true;
        int slash = path.indexOf('/');
        return slash > 0 && FOLDERS.contains(path.substring(0, slash)) && !path.contains("/profession_level/");
    }

    /** What the photo needs to know about one mob, read at shutter time. Absent values are null. Any thread. */
    record Traits(String variant, String color, String style, String villagerType, String profession, boolean baby,
                  boolean sheared, boolean tame, boolean angry, int wool, int size, boolean nectar) {
        static Traits of(String variant) { return new Traits(variant, null, null, null, null, false, false, false, false, 0xFFFFFF, 0, false); }
        Traits asBaby() { return new Traits(variant, color, style, villagerType, profession, true, sheared, tame, angry, wool, size, nectar); }
        Traits withSize(int size) { return new Traits(variant, color, style, villagerType, profession, baby, sheared, tame, angry, wool, size, nectar); }
        Traits angryWithNectar(boolean angry, boolean nectar) { return new Traits(variant, color, style, villagerType, profession, baby, sheared, tame, angry, wool, size, nectar); }
    }

    /** One textured mesh: a model id of {@link MobModels} and, per texture, the names to try. The first texture must exist. Any thread. */
    record Part(String model, List<List<String>> textures, List<Integer> tints) {}

    /** A resolved look: the parts with their texture names and the size factor. Any thread. */
    record Look(List<Resolved> parts, double scale) {}

    /** Holds the selected textures for a mob model. Any thread. */
    record Resolved(String model, List<String> textures, List<Integer> tints) {}

    private MobLook() {}

    /** The figure of a mob for the photo, or null (no model, no textures, mob models off): then it is a cloud or a block. */
    static MobFigure figure(Entity entity, BlockTextures textures) {
        if (textures == null || textures.entityCount() == 0) return null;
        String type = entity.getType().name().toLowerCase(Locale.ROOT);
        if (!TYPES.contains(type)) return null;
        Look look = resolve(type, traits(entity), key -> textures.entity(key) != null, MobModels.all().keySet()::contains);
        if (look == null) return null;
        List<MobFigure.Layer> layers = new ArrayList<>();
        for (Resolved part : look.parts()) {
            MobModels.Mesh mesh = MobModels.get(part.model());
            if (mesh == null) return null;
            SurfaceTexture[] images = new SurfaceTexture[part.textures().size()];
            int[] tints = new int[images.length];
            for (int i = 0; i < images.length; i++) {
                images[i] = textures.entity(part.textures().get(i));
                tints[i] = part.tints().get(i);
            }
            layers.add(new MobFigure.Layer(mesh, images, tints));
        }
        var at = entity.getLocation();
        return new MobFigure(layers, at.toVector(), at.getYaw(), look.scale());
    }

    /** The entity types that have a model. */
    static final Set<String> TYPES = Set.of("cow", "mooshroom", "pig", "chicken", "sheep", "zombie", "husk", "drowned", "zombie_villager",
            "skeleton", "stray", "wither_skeleton", "creeper", "spider", "cave_spider", "horse", "donkey", "mule", "skeleton_horse",
            "zombie_horse", "wolf", "cat", "ocelot", "villager", "enderman", "witch", "slime", "magma_cube", "phantom", "pillager", "vindicator",
            "evoker", "iron_golem", "goat", "fox", "bee", "frog", "axolotl", "rabbit", "llama", "trader_llama", "polar_bear", "panda", "turtle",
            "squid", "glow_squid", "blaze", "ghast", "piglin", "piglin_brute", "zombified_piglin", "hoglin", "zoglin", "strider", "warden",
            "allay", "sniffer", "camel", "armadillo", "breeze", "wandering_trader");

    /**
     * The look of a mob of {@code type} (Bukkit's entity type name, lower case) with these traits, given which textures
     * exist ({@code hasTexture}) and which models ({@code hasModel}); null when it has none.
     */
    static Look resolve(String type, Traits t, java.util.function.Predicate<String> hasTexture, java.util.function.Predicate<String> hasModel) {
        List<Part> parts = parts(type, t);
        if (parts == null) return null;
        if (t.baby()) {
            Look baby = build(parts, true, hasTexture, hasModel);
            if (baby != null) return new Look(baby.parts(), sizeScale(type, t.size()));
        }
        Look grown = build(parts, false, hasTexture, hasModel);
        return grown == null ? null : new Look(grown.parts(), (t.baby() ? 0.5 : 1) * sizeScale(type, t.size()));
    }

    /** The size factor of mobs that come in sizes, as the game draws them: slimes and magma cubes by size, phantoms a bit per size. */
    static double sizeScale(String type, int size) {
        return switch (type) {
            case "slime", "magma_cube" -> Math.clamp(size, 1, 16);
            case "phantom" -> 1 + 0.15 * Math.clamp(size, 0, 64);
            default -> 1;
        };
    }

    private static Look build(List<Part> parts, boolean baby, java.util.function.Predicate<String> hasTexture, java.util.function.Predicate<String> hasModel) {
        List<Resolved> out = new ArrayList<>();
        for (int p = 0; p < parts.size(); p++) {
            Part part = parts.get(p);
            String model = baby ? babyModel(part.model()) : part.model();
            if (model == null || !hasModel.test(model)) {
                if (p == 0) return null;
                continue;
            }
            List<String> names = new ArrayList<>();
            List<Integer> tints = new ArrayList<>();
            for (int i = 0; i < part.textures().size(); i++) {
                String found = null;
                for (String candidate : part.textures().get(i)) {
                    if (candidate == null) continue;
                    String name = baby ? babyTexture(candidate) : candidate;
                    if (name != null && hasTexture.test(name)) { found = name; break; }
                }
                if (found == null) {
                    if (i == 0) {
                        if (p == 0) return null;
                        names.clear();
                        break;
                    }
                    continue;
                }
                names.add(found);
                tints.add(part.tints().get(i));
            }
            if (!names.isEmpty()) out.add(new Resolved(model, List.copyOf(names), List.copyOf(tints)));
        }
        return out.isEmpty() ? null : new Look(List.copyOf(out), 1);
    }

    /** Baby models that have another name than "model_baby". */
    private static final Map<String, String> BABY_MODELS = Map.of("pig_cold", "pig_baby", "chicken_cold", "chicken_baby",
            "skeleton_horse", "horse_baby", "zombie_horse", "horse_baby", "sheep_wool", "sheep_baby_wool");

    static String babyModel(String model) {
        String named = BABY_MODELS.get(model);
        return named != null ? named : model + "_baby";
    }

    /** The baby texture of a texture name; villager type overlays live in their own folder, babies have no profession. */
    static String babyTexture(String name) {
        if (name.equals("sniffer/sniffer")) return "sniffer/snifflet";
        if (name.contains("/profession/")) return null;
        if (name.contains("/type/")) return name.replace("/type/", "/baby/");
        return name + "_baby";
    }

    private static final int NONE = 0xFFFFFF;

    private static List<Part> parts(String type, Traits t) {
        String v = t.variant() == null ? null : t.variant().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "cow" -> {
                String kind = v == null ? "temperate" : v;
                String model = kind.equals("cold") ? "cow_cold" : kind.equals("warm") ? "cow_warm" : "cow";
                yield List.of(part(model, NONE, "cow/cow_" + kind, "cow/" + kind + "_cow", kind.equals("temperate") ? "cow/cow" : null));
            }
            case "mooshroom" -> {
                String kind = v == null ? "red" : v;
                yield List.of(part("mooshroom", NONE, "cow/mooshroom_" + kind, "cow/" + kind + "_mooshroom"));
            }
            case "pig" -> {
                String kind = v == null ? "temperate" : v;
                yield List.of(part(kind.equals("cold") ? "pig_cold" : "pig", NONE, "pig/pig_" + kind, "pig/" + kind + "_pig",
                        kind.equals("temperate") ? "pig/pig" : null));
            }
            case "chicken" -> {
                String kind = v == null ? "temperate" : v;
                yield List.of(part(kind.equals("cold") ? "chicken_cold" : "chicken", NONE, "chicken/chicken_" + kind,
                        "chicken/" + kind + "_chicken", kind.equals("temperate") ? "chicken" : null));
            }
            case "sheep" -> t.sheared() ? List.of(part("sheep", NONE, "sheep/sheep"))
                    : List.of(part("sheep", NONE, "sheep/sheep"), part("sheep_wool", t.wool(), "sheep/sheep_wool", "sheep/sheep_fur"));
            case "zombie", "husk", "drowned" -> List.of(part(type, NONE, "zombie/" + type));
            case "zombie_villager" -> List.of(villager("zombie_villager", "zombie_villager", t));
            case "villager" -> List.of(villager("villager", "villager", t));
            case "skeleton", "stray", "wither_skeleton" -> List.of(part(type, NONE, "skeleton/" + type));
            case "creeper" -> List.of(part("creeper", NONE, "creeper/creeper"));
            case "spider", "cave_spider" -> List.of(part(type, NONE, "spider/" + type));
            case "horse" -> {
                String color = t.color() == null ? "brown" : t.color().replace("_", "");
                String style = t.style() == null ? "none" : t.style().replace("_", "");
                List<List<String>> textures = new ArrayList<>();
                textures.add(List.of("horse/horse_" + color));
                List<Integer> tints = new ArrayList<>(List.of(NONE));
                if (!style.equals("none")) {
                    textures.add(List.of("horse/horse_markings_" + style));
                    tints.add(NONE);
                }
                yield List.of(new Part("horse", textures, tints));
            }
            case "donkey", "mule" -> List.of(part(type, NONE, "horse/" + type));
            case "skeleton_horse" -> List.of(part(type, NONE, "horse/horse_skeleton"));
            case "zombie_horse" -> List.of(part(type, NONE, "horse/horse_zombie"));
            case "wolf" -> {
                String base = v == null || v.equals("pale") ? "wolf/wolf" : "wolf/wolf_" + v;
                String mood = t.tame() ? "_tame" : t.angry() ? "_angry" : "";
                yield List.of(part("wolf", NONE, base + mood, base, "wolf/wolf" + mood));
            }
            case "cat" -> {
                String kind = v == null ? "tabby" : v;
                yield List.of(part("cat", NONE, "cat/cat_" + kind, "cat/" + kind));
            }
            case "ocelot" -> List.of(part("ocelot", NONE, "cat/ocelot"));
            // 1.26.0 second round: the eyes of endermen and phantoms are a second texture on the same faces
            case "enderman" -> List.of(layered("enderman", List.of("enderman/enderman"), List.of("enderman/enderman_eyes")));
            case "phantom" -> List.of(layered("phantom", List.of("phantom/phantom", "phantom"), List.of("phantom/phantom_eyes", "phantom_eyes")));
            case "witch" -> List.of(part("witch", NONE, "witch/witch", "witch"));
            case "wandering_trader" -> List.of(part("villager", NONE, "wandering_trader/wandering_trader", "wandering_trader"));
            // the inner slime with its face, then the outer jelly (half see-through: it lets every other texel through)
            case "slime" -> List.of(part("slime", NONE, "slime/slime"), part("slime_outer", NONE, "slime/slime"));
            case "magma_cube" -> List.of(part("magma_cube", NONE, "slime/magmacube"));
            case "pillager", "vindicator", "evoker" -> List.of(part(type, NONE, "illager/" + type));
            case "iron_golem" -> List.of(part("iron_golem", NONE, "iron_golem/iron_golem"));
            case "goat" -> List.of(part("goat", NONE, "goat/goat"));
            case "fox" -> List.of("snow".equals(v) ? part("fox", NONE, "fox/fox_snow", "fox/snow_fox") : part("fox", NONE, "fox/fox"));
            case "bee" -> {
                String name = "bee/bee" + (t.angry() ? "_angry" : "") + (t.nectar() ? "_nectar" : "");
                yield List.of(part("bee", NONE, name, "bee/bee"));
            }
            case "frog" -> {
                String kind = v == null ? "temperate" : v;
                yield List.of(part("frog", NONE, "frog/frog_" + kind, "frog/" + kind + "_frog"));
            }
            case "axolotl" -> List.of(part("axolotl", NONE, "axolotl/axolotl_" + (v == null ? "lucy" : v)));
            case "rabbit" -> {
                String kind = v == null ? "brown" : switch (v) {
                    case "black_and_white" -> "white_splotched";
                    case "salt_and_pepper" -> "salt";
                    case "the_killer_bunny", "evil" -> "caerbannog";
                    default -> v;
                };
                yield List.of(part("rabbit", NONE, "rabbit/rabbit_" + kind, "rabbit/" + kind));
            }
            case "llama", "trader_llama" -> {
                String color = t.color() == null ? "creamy" : t.color();
                yield List.of(part(type, NONE, "llama/llama_" + color, "llama/" + color));
            }
            case "polar_bear" -> List.of(part("polar_bear", NONE, "bear/polarbear"));
            case "panda" -> {
                String gene = v == null ? "normal" : v;
                yield List.of(gene.equals("normal") ? part("panda", NONE, "panda/panda")
                        : part("panda", NONE, "panda/panda_" + gene, "panda/" + gene + "_panda"));
            }
            case "turtle" -> List.of(part("turtle", NONE, "turtle/turtle", "turtle/big_sea_turtle"));
            case "squid", "glow_squid" -> List.of(part(type, NONE, "squid/" + type));
            case "blaze" -> List.of(part("blaze", NONE, "blaze/blaze", "blaze"));
            case "ghast" -> List.of(part("ghast", NONE, "ghast/ghast"));
            case "piglin", "piglin_brute", "zombified_piglin" -> List.of(part(type, NONE, "piglin/" + type));
            case "hoglin", "zoglin" -> List.of(part(type, NONE, "hoglin/" + type));
            case "strider" -> List.of(part("strider", NONE, "strider/strider"));
            case "warden" -> List.of(part("warden", NONE, "warden/warden"));
            case "allay" -> List.of(part("allay", NONE, "allay/allay"));
            case "sniffer" -> List.of(part("sniffer", NONE, "sniffer/sniffer"));
            case "camel" -> List.of(part("camel", NONE, "camel/camel"));
            case "armadillo" -> List.of(part("armadillo", NONE, "armadillo/armadillo"));
            case "breeze" -> List.of(part("breeze", NONE, "breeze/breeze"), part("breeze_eyes", NONE, "breeze/breeze_eyes"));
            default -> null;
        };
    }

    private static Part villager(String model, String folder, Traits t) {
        String kind = t.villagerType() == null ? "plains" : t.villagerType();
        List<List<String>> textures = new ArrayList<>();
        textures.add(List.of(folder + "/" + folder));
        textures.add(List.of(folder + "/type/" + kind));
        List<Integer> tints = new ArrayList<>(List.of(NONE, NONE));
        if (t.profession() != null && !t.profession().equals("none")) {
            textures.add(List.of(folder + "/profession/" + t.profession()));
            tints.add(NONE);
        }
        return new Part(model, textures, tints);
    }

    /** A model with a base texture and an overlay on the same faces (glowing eyes); the overlay may be missing. */
    private static Part layered(String model, List<String> base, List<String> overlay) {
        return new Part(model, List.of(List.copyOf(base), List.copyOf(overlay)), List.of(NONE, NONE));
    }

    private static Part part(String model, int tint, String... names) {
        List<String> list = new ArrayList<>();
        for (String name : names) if (name != null) list.add(name);
        return new Part(model, List.of(List.copyOf(list)), List.of(tint));
    }

    // ------------------------------------------------------------------ reading the entity

    /** Reads the traits; methods that only some server versions have are looked up by name, so none of them is required. */
    static Traits traits(Entity entity) {
        String type = entity.getType().name().toLowerCase(Locale.ROOT);
        String variant = switch (type) {
            case "cat" -> key(entity, "getCatType");
            case "cow", "pig", "chicken", "wolf", "mooshroom", "frog", "axolotl" -> key(entity, "getVariant");
            case "fox" -> key(entity, "getFoxType");
            case "rabbit" -> key(entity, "getRabbitType");
            case "panda" -> key(entity, "getCombinedGene", "getMainGene");
            default -> null;
        };
        String color = null, style = null, villagerType = null, profession = null;
        if (type.equals("llama") || type.equals("trader_llama")) color = key(entity, "getColor");
        if (type.equals("horse")) {
            color = key(entity, "getColor");
            style = key(entity, "getStyle");
        }
        if (type.equals("villager") || type.equals("zombie_villager")) {
            villagerType = key(entity, "getVillagerType");
            profession = key(entity, "getProfession", "getVillagerProfession");
        }
        boolean baby = entity instanceof Ageable ageable && !ageable.isAdult();
        boolean sheared = false, tame = false, angry = false;
        int wool = NONE;
        if (entity instanceof Sheep sheep) {
            sheared = sheep.isSheared();
            var dye = sheep.getColor();
            if (dye != null) wool = dye.getColor().asRGB();
        }
        if (entity instanceof Tameable tameable) tame = tameable.isTamed();
        if (entity instanceof org.bukkit.entity.Wolf wolf) angry = wolf.isAngry();
        boolean nectar = false;
        if (entity instanceof org.bukkit.entity.Bee bee) {
            angry = bee.getAnger() > 0;
            nectar = bee.hasNectar();
        }
        int size = 0;
        if (entity instanceof org.bukkit.entity.Slime slime) size = slime.getSize();
        if (entity instanceof org.bukkit.entity.Phantom phantom) size = phantom.getSize();
        return new Traits(variant, color, style, villagerType, profession, baby, sheared, tame, angry, wool, size, nectar);
    }

    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static final Method MISSING;
    static {
        try { MISSING = Object.class.getMethod("hashCode"); } catch (NoSuchMethodException impossible) { throw new IllegalStateException(impossible); }
    }

    /** The key ("ashen", "plains") or lower-case enum name of the first of these getters the entity has; null without. */
    static String key(Object entity, String... getters) {
        for (String getter : getters) {
            Method method = METHODS.computeIfAbsent(entity.getClass().getName() + "#" + getter, k -> {
                try { return entity.getClass().getMethod(getter); } catch (NoSuchMethodException | SecurityException none) { return MISSING; }
            });
            if (method == MISSING) continue;
            try {
                return name(method.invoke(entity));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
                // try the next getter
            }
        }
        return null;
    }

    static String name(Object value) {
        if (value == null) return null;
        if (value instanceof Keyed keyed) {
            try { return keyed.getKey().getKey(); } catch (RuntimeException | LinkageError unkeyed) { /* below */ }
        }
        if (value instanceof Enum<?> constant) return constant.name().toLowerCase(Locale.ROOT);
        if (value instanceof Boolean flag) return flag.toString();
        return null;
    }
}
