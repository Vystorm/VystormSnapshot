import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Developer tool, not part of the plugin: writes the box models of some vanilla mobs as plain numbers
 * (src/main/resources/mob-models.txt). It reads the model code of a Minecraft client jar, which must be on the class
 * path with its libraries; no texture or other asset is copied.
 *
 * <pre>java -cp "client.jar;libs/*" tools/MobModelDump.java out.txt</pre>
 *
 * Every line "quad" is one face: four corners (x y z in blocks, feet at y 0, the mob looking towards +z) and the texture
 * corners (u v in 0..1) of each corner. Poses are the layer's rest pose plus the few idle poses vanilla sets in setupAnim.
 */
public class MobModelDump {
    record Spec(String id, String layer, String layerPart, double scale, Map<String, float[]> pose) {}

    public static void main(String[] args) throws Exception {
        Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
        Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        Class<?> defs = Class.forName("net.minecraft.client.model.geom.LayerDefinitions");
        Map<?, ?> roots = (Map<?, ?>) defs.getMethod("createRoots").invoke(null);
        Map<String, Object> byName = new TreeMap<>();
        for (var e : roots.entrySet()) byName.put(e.getKey().toString(), e.getValue());
        if (args.length > 1 && args[1].equals("list")) { byName.keySet().forEach(System.out::println); return; }
        float half = (float) (Math.PI / 2);
        Map<String, float[]> zombieArms = Map.of("right_arm", new float[]{-half, 0, 0}, "left_arm", new float[]{-half, 0, 0});
        String table = "cow cow|cow_cold cold_cow|cow_warm warm_cow|cow_baby cow_baby|cow_cold_baby cold_cow_baby|cow_warm_baby warm_cow_baby"
                + "|mooshroom mooshroom|mooshroom_baby mooshroom_baby|pig pig|pig_cold cold_pig|pig_baby pig_baby|chicken chicken"
                + "|chicken_cold cold_chicken|chicken_baby chicken_baby|sheep sheep|sheep_wool sheep#wool|sheep_baby sheep_baby"
                + "|sheep_baby_wool sheep_baby#wool|zombie zombie|zombie_baby zombie_baby|husk husk|husk_baby husk_baby|drowned drowned"
                + "|drowned_baby drowned_baby|zombie_villager zombie_villager|zombie_villager_baby zombie_villager_baby|skeleton skeleton"
                + "|stray stray|wither_skeleton wither_skeleton|creeper creeper|spider spider|cave_spider cave_spider|horse horse"
                + "|horse_baby horse_baby|donkey donkey|donkey_baby donkey_baby|mule mule|mule_baby mule_baby|skeleton_horse skeleton_horse"
                + "|zombie_horse zombie_horse|wolf wolf|wolf_baby wolf_baby|cat cat|cat_baby cat_baby|ocelot ocelot|ocelot_baby ocelot_baby"
                + "|villager villager|villager_baby villager_baby"
                + "|enderman enderman|witch witch|slime slime|slime_outer slime#outer|magma_cube magma_cube|phantom phantom"
                + "|pillager pillager|vindicator vindicator|evoker evoker|iron_golem iron_golem|goat goat|goat_baby goat_baby|fox fox|fox_baby fox_baby"
                + "|bee bee|bee_baby bee_baby|frog frog|axolotl axolotl|axolotl_baby axolotl_baby|rabbit rabbit|rabbit_baby rabbit_baby"
                + "|llama llama|llama_baby llama_baby|trader_llama trader_llama|trader_llama_baby trader_llama_baby|polar_bear polar_bear"
                + "|polar_bear_baby polar_bear_baby|panda panda|panda_baby panda_baby|turtle turtle|turtle_baby turtle_baby|squid squid"
                + "|squid_baby squid_baby|glow_squid glow_squid|glow_squid_baby glow_squid_baby|blaze blaze|ghast ghast|piglin piglin"
                + "|piglin_baby piglin_baby|piglin_brute piglin_brute|zombified_piglin zombified_piglin|zombified_piglin_baby zombified_piglin_baby"
                + "|hoglin hoglin|hoglin_baby hoglin_baby|zoglin zoglin|zoglin_baby zoglin_baby|strider strider|strider_baby strider_baby"
                + "|warden warden|allay allay|sniffer sniffer|sniffer_baby sniffer_baby|camel camel|camel_baby camel_baby|armadillo armadillo"
                + "|armadillo_baby armadillo_baby|breeze breeze|breeze_eyes breeze#eyes";
        List<Spec> specs = new ArrayList<>();
        for (String entry : table.split("\\|")) {
            String[] p = entry.split(" ");
            String layer = "minecraft:" + (p[1].contains("#") ? p[1] : p[1] + "#main");
            boolean undead = p[0].startsWith("zombie") && !p[0].contains("horse") || p[0].startsWith("husk") || p[0].startsWith("drowned");
            specs.add(new Spec(p[0], layer, null, 1, undead ? zombieArms : Map.of()));
        }
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))) {
            out.println("# Vystorm Snapshot mob box models: numbers taken from the model code of the Minecraft client,");
            out.println("# written by tools/MobModelDump.java. No textures are in this file.");
            for (Spec spec : specs) {
                Object layer = byName.get(spec.layer);
                if (layer == null) { System.err.println("missing layer " + spec.layer); continue; }
                Object root = layer.getClass().getMethod("bakeRoot").invoke(layer);
                Field mat = layer.getClass().getDeclaredField("material");
                mat.setAccessible(true);
                Object material = mat.get(layer);
                int tw = (int) field(material, "xTexSize"), th = (int) field(material, "yTexSize");
                String posed = idle(spec.id, root);
                if (posed != null) spec = new Spec(spec.id, spec.layer, spec.layerPart, spec.scale, Map.of());
                List<String> quads = new ArrayList<>();
                walk(root, "", spec, new double[][]{{1, 0, 0, 0}, {0, 1, 0, 0}, {0, 0, 1, 0}}, quads, tw, th);
                out.println("model " + spec.id + " " + quads.size());
                quads.forEach(out::println);
                double lo = 9, hi = -9, w = 0;
                for (String q : quads) { String[] n = q.split(" "); for (int c = 0; c < 4; c++) { double yy = Double.parseDouble(n[2 + c * 5]); lo = Math.min(lo, yy); hi = Math.max(hi, yy); w = Math.max(w, Math.abs(Double.parseDouble(n[1 + c * 5]))); } }
                System.out.println(spec.id + ": " + quads.size() + " quads, texture " + tw + "x" + th + ", y " + fmt(lo) + ".." + fmt(hi) + ", half width " + fmt(w));
            }
        }
    }

    /** Renderer translations that are not in the layer (blocks, the mob looking towards +z): squids hang from their body, phantoms are drawn lower (the renderer moves them after its flip). */
    static final Map<String, double[]> OFFSETS = Map.of("squid", new double[]{0, -0.7, 0}, "glow_squid", new double[]{0, -0.7, 0},
            "squid_baby", new double[]{0, -0.35, 0}, "glow_squid_baby", new double[]{0, -0.35, 0}, "phantom", new double[]{0, -1.3125, -0.1875});

    static final Map<String, String> MODELS = new LinkedHashMap<>();
    static {
        String m = "net.minecraft.client.model.";
        for (String id : List.of("cow", "cow_cold", "cow_warm", "cow_baby", "cow_cold_baby", "cow_warm_baby", "mooshroom", "mooshroom_baby"))
            MODELS.put(id, m + "animal.cow." + (id.endsWith("baby") ? "BabyCowModel" : "CowModel"));
        MODELS.put("pig", m + "animal.pig.PigModel"); MODELS.put("pig_cold", m + "animal.pig.ColdPigModel"); MODELS.put("pig_baby", m + "animal.pig.BabyPigModel");
        MODELS.put("chicken", m + "animal.chicken.AdultChickenModel"); MODELS.put("chicken_cold", m + "animal.chicken.ColdChickenModel");
        MODELS.put("chicken_baby", m + "animal.chicken.BabyChickenModel");
        MODELS.put("sheep", m + "animal.sheep.SheepModel"); MODELS.put("sheep_baby", m + "animal.sheep.BabySheepModel");
        MODELS.put("sheep_wool", m + "animal.sheep.SheepFurModel"); MODELS.put("sheep_baby_wool", m + "animal.sheep.SheepFurModel");
        for (String id : List.of("zombie", "husk")) MODELS.put(id, m + "monster.zombie.ZombieModel");
        for (String id : List.of("zombie_baby", "husk_baby")) MODELS.put(id, m + "monster.zombie.BabyZombieModel");
        MODELS.put("drowned", m + "monster.zombie.DrownedModel"); MODELS.put("drowned_baby", m + "monster.zombie.BabyDrownedModel");
        MODELS.put("zombie_villager", m + "monster.zombie.ZombieVillagerModel"); MODELS.put("zombie_villager_baby", m + "monster.zombie.BabyZombieVillagerModel");
        for (String id : List.of("skeleton", "stray", "wither_skeleton")) MODELS.put(id, m + "monster.skeleton.SkeletonModel");
        MODELS.put("creeper", m + "monster.creeper.CreeperModel");
        MODELS.put("spider", m + "monster.spider.SpiderModel"); MODELS.put("cave_spider", m + "monster.spider.SpiderModel");
        for (String id : List.of("horse", "skeleton_horse", "zombie_horse")) MODELS.put(id, m + "animal.equine.HorseModel");
        MODELS.put("horse_baby", m + "animal.equine.BabyHorseModel");
        for (String id : List.of("donkey", "mule")) MODELS.put(id, m + "animal.equine.DonkeyModel");
        for (String id : List.of("donkey_baby", "mule_baby")) MODELS.put(id, m + "animal.equine.BabyDonkeyModel");
        MODELS.put("wolf", m + "animal.wolf.AdultWolfModel"); MODELS.put("wolf_baby", m + "animal.wolf.BabyWolfModel");
        MODELS.put("cat", m + "animal.feline.AdultCatModel"); MODELS.put("cat_baby", m + "animal.feline.BabyCatModel");
        MODELS.put("ocelot", m + "animal.feline.AdultOcelotModel"); MODELS.put("ocelot_baby", m + "animal.feline.BabyOcelotModel");
        MODELS.put("villager", m + "npc.VillagerModel"); MODELS.put("villager_baby", m + "npc.BabyVillagerModel");
        String[][] more = {{"enderman", "monster.enderman.EndermanModel"}, {"witch", "monster.witch.WitchModel"},
                {"slime", "monster.slime.SlimeModel"}, {"slime_outer", "monster.slime.SlimeModel"}, {"magma_cube", "monster.slime.MagmaCubeModel"},
                {"phantom", "monster.phantom.PhantomModel"}, {"pillager", "monster.illager.IllagerModel"}, {"vindicator", "monster.illager.IllagerModel"},
                {"evoker", "monster.illager.IllagerModel"}, {"iron_golem", "animal.golem.IronGolemModel"}, {"goat", "animal.goat.GoatModel"},
                {"goat_baby", "animal.goat.BabyGoatModel"}, {"fox", "animal.fox.AdultFoxModel"}, {"fox_baby", "animal.fox.BabyFoxModel"},
                {"bee", "animal.bee.AdultBeeModel"}, {"bee_baby", "animal.bee.BabyBeeModel"}, {"frog", "animal.frog.FrogModel"},
                {"axolotl", "animal.axolotl.AdultAxolotlModel"}, {"axolotl_baby", "animal.axolotl.BabyAxolotlModel"},
                {"rabbit", "animal.rabbit.AdultRabbitModel"}, {"rabbit_baby", "animal.rabbit.BabyRabbitModel"}, {"llama", "animal.llama.LlamaModel"},
                {"llama_baby", "animal.llama.BabyLlamaModel"}, {"trader_llama", "animal.llama.LlamaModel"}, {"trader_llama_baby", "animal.llama.BabyLlamaModel"},
                {"polar_bear", "animal.polarbear.PolarBearModel"}, {"polar_bear_baby", "animal.polarbear.BabyPolarBearModel"},
                {"panda", "animal.panda.PandaModel"}, {"panda_baby", "animal.panda.BabyPandaModel"}, {"turtle", "animal.turtle.AdultTurtleModel"},
                {"turtle_baby", "animal.turtle.BabyTurtleModel"}, {"squid", "animal.squid.SquidModel"}, {"squid_baby", "animal.squid.BabySquidModel"},
                {"glow_squid", "animal.squid.SquidModel"}, {"glow_squid_baby", "animal.squid.BabySquidModel"}, {"blaze", "monster.blaze.BlazeModel"},
                {"ghast", "monster.ghast.GhastModel"}, {"piglin", "monster.piglin.AdultPiglinModel"}, {"piglin_baby", "monster.piglin.BabyPiglinModel"},
                {"piglin_brute", "monster.piglin.AdultPiglinModel"}, {"zombified_piglin", "monster.piglin.AdultZombifiedPiglinModel"},
                {"zombified_piglin_baby", "monster.piglin.BabyZombifiedPiglinModel"}, {"hoglin", "monster.hoglin.HoglinModel"},
                {"hoglin_baby", "monster.hoglin.BabyHoglinModel"}, {"zoglin", "monster.hoglin.HoglinModel"}, {"zoglin_baby", "monster.hoglin.BabyHoglinModel"},
                {"strider", "monster.strider.AdultStriderModel"}, {"strider_baby", "monster.strider.BabyStriderModel"}, {"warden", "monster.warden.WardenModel"},
                {"allay", "animal.allay.AllayModel"}, {"sniffer", "animal.sniffer.SnifferModel"}, {"sniffer_baby", "animal.sniffer.SniffletModel"},
                {"camel", "animal.camel.AdultCamelModel"}, {"camel_baby", "animal.camel.BabyCamelModel"}, {"armadillo", "animal.armadillo.AdultArmadilloModel"},
                {"armadillo_baby", "animal.armadillo.BabyArmadilloModel"}, {"breeze", "monster.breeze.BreezeModel"}, {"breeze_eyes", "monster.breeze.BreezeModel"}};
        for (String[] pair : more) MODELS.put(pair[0], m + pair[1]);
    }

    /** Runs the model's own setupAnim with a fresh render state (standing still, tick 0); null when that is not possible. */
    static String idle(String id, Object root) {
        String name = MODELS.get(id);
        if (name == null) { System.out.println(id + ": rest pose (no model class)"); return null; }
        try {
            Class<?> type = Class.forName(name);
            Object model = null;
            for (var c : type.getConstructors()) if (c.getParameterCount() == 1) { model = c.newInstance(root); break; }
            if (model == null) throw new IllegalStateException("no constructor");
            Method best = null;
            for (Method method : type.getMethods())
                if (method.getName().equals("setupAnim") && method.getParameterCount() == 1 && !method.isBridge()
                        && (best == null || best.getParameterTypes()[0].isAssignableFrom(method.getParameterTypes()[0]))) best = method;
            if (best == null) throw new IllegalStateException("no setupAnim");
            Class<?> stateType = best.getParameterTypes()[0];
            Object state = stateType.getConstructor().newInstance();
            best.invoke(model, state);
            return stateType.getSimpleName();
        } catch (Throwable failed) {
            System.out.println(id + ": rest pose (" + failed + ")");
            return null;
        }
    }

    static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    /** m is a 3x4 affine matrix in model pixels. */
    @SuppressWarnings("unchecked")
    static void walk(Object part, String name, Spec spec, double[][] parent, List<String> quads, int tw, int th) throws Exception {
        if (!(boolean) part.getClass().getField("visible").get(part)) return;
        float x = part.getClass().getField("x").getFloat(part), y = part.getClass().getField("y").getFloat(part), z = part.getClass().getField("z").getFloat(part);
        float xr = part.getClass().getField("xRot").getFloat(part), yr = part.getClass().getField("yRot").getFloat(part), zr = part.getClass().getField("zRot").getFloat(part);
        float xs = part.getClass().getField("xScale").getFloat(part), ys = part.getClass().getField("yScale").getFloat(part), zs = part.getClass().getField("zScale").getFloat(part);
        float[] extra = spec.pose.get(name);
        if (extra != null) { xr += extra[0]; yr += extra[1]; zr += extra[2]; }
        // translate, then rotate Z*Y*X (Quaternionf.rotationZYX), then scale: as ModelPart.translateAndRotate
        double[][] rot = mul(mul(rz(zr), ry(yr)), rx(xr));
        double[][] local = {
                {rot[0][0] * xs, rot[0][1] * ys, rot[0][2] * zs, x},
                {rot[1][0] * xs, rot[1][1] * ys, rot[1][2] * zs, y},
                {rot[2][0] * xs, rot[2][1] * ys, rot[2][2] * zs, z}};
        double[][] m = affine(parent, local);
        List<Object> cubes = part.getClass().getField("skipDraw").getBoolean(part) ? List.of() : (List<Object>) field(part, "cubes");
        for (Object cube : cubes) {
            Object[] polygons = (Object[]) cube.getClass().getField("polygons").get(cube);
            for (Object polygon : polygons) {
                Object[] vertices = (Object[]) polygon.getClass().getMethod("vertices").invoke(polygon);
                StringBuilder line = new StringBuilder("quad");
                for (Object v : vertices) {
                    double vx = (float) v.getClass().getMethod("x").invoke(v), vy = (float) v.getClass().getMethod("y").invoke(v), vz = (float) v.getClass().getMethod("z").invoke(v);
                    double px = m[0][0] * vx + m[0][1] * vy + m[0][2] * vz + m[0][3];
                    double py = m[1][0] * vx + m[1][1] * vy + m[1][2] * vz + m[1][3];
                    double pz = m[2][0] * vx + m[2][1] * vy + m[2][2] * vz + m[2][3];
                    // entity renderer: scale(-1,-1,1), translate(0,-1.501,0), turned 180 degrees: x stays, y up, z flips
                    double s = spec.scale / 16.0;
                    double wx = px * s, wy = (24.016 - py) * s, wz = -pz * s;
                    double[] shift = OFFSETS.get(spec.id);
                    if (shift != null) { wx += shift[0]; wy += shift[1]; wz += shift[2]; }
                    float u = (float) v.getClass().getMethod("u").invoke(v), vv = (float) v.getClass().getMethod("v").invoke(v);
                    line.append(' ').append(fmt(wx)).append(' ').append(fmt(wy)).append(' ').append(fmt(wz)).append(' ').append(fmt(u)).append(' ').append(fmt(vv));
                }
                quads.add(line.toString());
            }
        }
        Map<String, Object> children = (Map<String, Object>) field(part, "children");
        for (var child : children.entrySet()) walk(child.getValue(), child.getKey(), spec, m, quads, tw, th);
    }

    static String fmt(double d) {
        String s = String.format(Locale.ROOT, "%.4f", d);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") ? "0" : s;
    }
    static double[][] rx(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][]{{1, 0, 0}, {0, c, -s}, {0, s, c}}; }
    static double[][] ry(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][]{{c, 0, s}, {0, 1, 0}, {-s, 0, c}}; }
    static double[][] rz(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][]{{c, -s, 0}, {s, c, 0}, {0, 0, 1}}; }
    static double[][] mul(double[][] a, double[][] b) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) r[i][j] += a[i][k] * b[k][j];
        return r;
    }
    static double[][] affine(double[][] a, double[][] b) {
        double[][] r = new double[3][4];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 4; j++) for (int k = 0; k < 3; k++) r[i][j] += a[i][k] * b[k][j];
            r[i][3] += a[i][3];
        }
        return r;
    }
}
