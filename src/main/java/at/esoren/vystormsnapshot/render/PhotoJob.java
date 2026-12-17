package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Optics;
import at.esoren.vystormsnapshot.camera.internal.Quality;
import at.esoren.vystormsnapshot.camera.internal.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * One photo being taken: casts rays from the camera position, a few pixels per tick so even large servers never stall.
 * Entities are captured once at the shutter moment (their boxes), blocks are read pixel by pixel. With
 * {@link Quality#NORMAL} every map pixel gets one ray through its middle (1.22.0); finer qualities look closer where a
 * pixel is not one plain surface and dither the result (see {@link Quality}).
 * Server thread only. Internal, not API.
 */
public final class PhotoJob {
    /** Holds a visible entity for ray tests. Server thread only. */
    private record Target(BoundingBox box, int color, Figure figure, boolean cloud) {}
    /** rendering.mob-models: mobs without a model are effect clouds (1.26.0); off: coloured blocks as before. */
    private boolean clouds = true;

    private static final Map<String, Integer> ENTITY_COLORS = Map.ofEntries(
            Map.entry("ZOMBIE", 0x4E7A36), Map.entry("HUSK", 0x9C8A5A), Map.entry("DROWNED", 0x3E8A7E), Map.entry("SKELETON", 0xC9C9C9),
            Map.entry("STRAY", 0xA9BDC0), Map.entry("CREEPER", 0x55B04A), Map.entry("SPIDER", 0x3A3030), Map.entry("ENDERMAN", 0x161616),
            Map.entry("PIG", 0xF0A5A2), Map.entry("COW", 0x4A3324), Map.entry("MOOSHROOM", 0xA12A22), Map.entry("SHEEP", 0xE6E6E6),
            Map.entry("CHICKEN", 0xF2F2F2), Map.entry("HORSE", 0x8B5A2B), Map.entry("DONKEY", 0x7A6A5A), Map.entry("MULE", 0x5A3A22),
            Map.entry("CAMEL", 0xC9A060), Map.entry("LLAMA", 0xD8C8A8), Map.entry("WOLF", 0xD8D0C8), Map.entry("CAT", 0xC08040),
            Map.entry("FOX", 0xD8742A), Map.entry("VILLAGER", 0x9C6B4A), Map.entry("WANDERING_TRADER", 0x3A5A9A), Map.entry("IRON_GOLEM", 0xC8C0B8),
            Map.entry("SLIME", 0x70C060), Map.entry("BEE", 0xE8C030), Map.entry("AXOLOTL", 0xF0A0C0), Map.entry("PLAYER", 0x3A63A8),
            Map.entry("ARMOR_STAND", 0x9A7A50), Map.entry("BOAT", 0x9A7A50), Map.entry("MINECART", 0x7A7A7A), Map.entry("GHAST", 0xF0F0F0),
            Map.entry("BLAZE", 0xE8A020), Map.entry("WITCH", 0x4A2A5A), Map.entry("PILLAGER", 0x5A5A5A), Map.entry("PANDA", 0xEEEEEE),
            // 1.26.0: colours of the effect clouds of mobs without a model
            Map.entry("GUARDIAN", 0x5E9A8C), Map.entry("ELDER_GUARDIAN", 0xC8C4A8), Map.entry("DOLPHIN", 0x8AA0B8), Map.entry("COD", 0xB09A70),
            Map.entry("SALMON", 0xA84838), Map.entry("TROPICAL_FISH", 0xF09030), Map.entry("PUFFERFISH", 0xE8C040), Map.entry("TADPOLE", 0x5A4030),
            Map.entry("PARROT", 0xD03030), Map.entry("BAT", 0x4A3A2A), Map.entry("SNOW_GOLEM", 0xF0F6F6), Map.entry("SHULKER", 0x9A6A9A),
            Map.entry("SILVERFISH", 0x8A8A8A), Map.entry("ENDERMITE", 0x3A2A4A), Map.entry("VEX", 0x9AA8C0), Map.entry("RAVAGER", 0x5A5048),
            Map.entry("WITHER", 0x2A2A2A), Map.entry("ENDER_DRAGON", 0x1C1C24), Map.entry("CREAKING", 0x5A4A3A), Map.entry("BOGGED", 0x6A7A4A),
            Map.entry("ILLUSIONER", 0x3A5A9A), Map.entry("COPPER_GOLEM", 0xC07050), Map.entry("WARDEN", 0x1E3A44), Map.entry("SNIFFER", 0x8A3A2A));

    /** Largest colour difference (per channel, 0..255) the two first samples of a pixel may show and still count as one surface. */
    static final int AGREE = 20;
    /** Surface key of the sky/fog (no hit). */
    static final long SKY = Long.MIN_VALUE;

    private final World world;
    private final Vector origin;
    /** The camera's place: on Folia the photo develops on the thread of its region. */
    private final Location at;
    private final double maxDistance;
    private final double daylight;
    private final boolean nether, end;
    private final List<Target> targets = new ArrayList<>();
    private final int width, height;
    private final double flashRange;
    private final byte[] pixels;
    private final Consumer<byte[]> done;
    private final Style style;
    private final Style.Frame frame;
    private final BlockTextures textures;
    private final Quality quality;
    private final Optics.Camera camera;
    /** Rendering progress: next pixel to develop. */
    private int row, column;
    private Dither dither;
    /** Surface the last {@link #trace} hit; colour difference of a hit surface counts in {@link #AGREE}. */
    private long lastKey;
    // statistics for /snapshot status
    private long rays, nanos, deliverNanos;
    private int steps;
    private final long started = System.nanoTime();

    /** {@code tilesX}×{@code tilesY} maps in one picture; {@code flashRange} > 0 lights up the near scene. */
    PhotoJob(Location eye, Entity photographer, double fov, double maxDistance, int tilesX, int tilesY, double flashRange, Consumer<byte[]> done) {
        this(eye, photographer, fov, maxDistance, tilesX, tilesY, flashRange, Style.COLOR, Style.Frame.NONE, done);
    }

    /** As above, developed in a film {@code style} and with a {@code frame} around the whole picture. */
    PhotoJob(Location eye, Entity photographer, double fov, double maxDistance, int tilesX, int tilesY, double flashRange,
             Style style, Style.Frame frame, Consumer<byte[]> done) {
        this(eye,photographer,fov,maxDistance,tilesX,tilesY,flashRange,style,frame,BlockTextures.EMPTY,null,done);
    }

    PhotoJob(Location eye, Entity photographer, double fov, double maxDistance, int tilesX, int tilesY, double flashRange,
             Style style, Style.Frame frame, BlockTextures textures, SkinCache skins, Consumer<byte[]> done) {
        this(eye,photographer,photographer instanceof Player p?p:null,fov,maxDistance,tilesX,tilesY,flashRange,style,frame,textures,skins,done);
    }

    PhotoJob(Location eye, Entity photographer, Player viewer, double fov, double maxDistance, int tilesX, int tilesY, double flashRange,
             Style style, Style.Frame frame, BlockTextures textures, SkinCache skins, Consumer<byte[]> done) {
        this(eye, photographer, viewer, fov, maxDistance, tilesX, tilesY, flashRange, style, frame, textures, skins, Quality.NORMAL, done);
    }

    /** Internal, not API. */
    public PhotoJob(Location eye, Entity photographer, Player viewer, double fov, double maxDistance, int tilesX, int tilesY, double flashRange,
             Style style, Style.Frame frame, BlockTextures textures, SkinCache skins, Quality quality, Consumer<byte[]> done) {
        this.textures=textures;
        this.style = style;
        this.frame = frame;
        this.quality = quality == null ? Quality.NORMAL : quality;
        this.width = tilesX * Optics.SIZE;
        this.height = tilesY * Optics.SIZE;
        this.flashRange = flashRange;
        this.pixels = new byte[width * height];
        this.world = eye.getWorld();
        this.origin = eye.toVector();
        this.at = eye.clone();
        this.camera = new Optics.Camera(eye.getYaw(), eye.getPitch(), fov, width, height);
        this.maxDistance = maxDistance;
        this.daylight = Optics.daylight(world.getTime());
        this.nether = world.getEnvironment() == World.Environment.NETHER;
        this.end = world.getEnvironment() == World.Environment.THE_END;
        this.done = done;
        List<Entity> candidates = new ArrayList<>();
        java.util.Collection<Entity> nearby;
        try { nearby = world.getNearbyEntities(eye, maxDistance, maxDistance, maxDistance); }
        catch (IllegalStateException | UnsupportedOperationException elsewhere) {
            // Folia: the box reaches into another region; only the entities of this region are in the photo
            double near = 16;
            try { nearby = world.getNearbyEntities(eye, near, near, near); }
            catch (IllegalStateException | UnsupportedOperationException stillElsewhere) { nearby = List.of(); }
        }
        for (Entity entity : nearby) {
            if (entity.equals(photographer) || !(entity instanceof LivingEntity || entity instanceof Vehicle)) continue;
            if (entity instanceof LivingEntity living && living.isInvisible()) continue;
            if(viewer!=null && !entity.equals(viewer) && !viewer.canSee(entity))continue;
            candidates.add(entity);
        }
        if (candidates.size() > 64) {
            candidates.sort(java.util.Comparator.comparing((Entity e) -> !camera.inFrame(e.getBoundingBox().getCenter().subtract(origin)))
                    .thenComparingDouble(e -> e.getBoundingBox().getCenter().distanceSquared(origin)));
        }
        for (Entity entity : candidates) {
            Figure figure=null;
            if(skins!=null && entity instanceof Player player) {
                skins.request(player);
                PlayerFigure.Skin skin=skins.get(player.getUniqueId());
                if(skin!=null)figure=new PlayerFigure(skin,player.getLocation().toVector(),player.getLocation().getYaw(),player.getBoundingBox().getHeight());
            } else if (!(entity instanceof Player)) {
                // 1.26.0: mobs as their models with the textures of textures.zip; without them a coloured block
                try { figure = MobLook.figure(entity, textures); }
                catch (RuntimeException | LinkageError unreadable) { figure = null; }
            }
            int color = entityColor(entity.getType().name());
            boolean cloud = false;
            // a mob without a model or texture: a cloud of particles in its colours instead of a solid block
            if (figure == null && entity instanceof org.bukkit.entity.Mob) {
                figure = new EffectCloud(entity.getBoundingBox(), color, entity.getEntityId());
                cloud = true;
            }
            targets.add(new Target(entity.getBoundingBox(), color, figure, cloud));
            if (targets.size() >= 64) break;
        }
        if (this.quality != Quality.NORMAL) {
            dither = new Dither(width);
        }
    }

    /** Internal, not API. */
    public static int entityColor(String type) {
        Integer exact = ENTITY_COLORS.get(type.toUpperCase(Locale.ROOT));
        if (exact != null) return exact;
        // ZOMBIE_VILLAGER → ZOMBIE: the earliest match in the name wins (the creature, not what it was)
        String upper = type.toUpperCase(Locale.ROOT);
        int bestAt = Integer.MAX_VALUE, color = 0x8A7A6A;
        for (Map.Entry<String, Integer> entry : ENTITY_COLORS.entrySet()) {
            int at = upper.indexOf(entry.getKey());
            if (at >= 0 && at < bestAt) { bestAt = at; color = entry.getValue(); }
        }
        return color;
    }

    /** rendering.mob-models off: mobs without a model are coloured blocks again, not effect clouds. Internal, not API. */
    public PhotoJob withoutMobClouds() {
        clouds = false;
        return this;
    }

    /** photo-quality.dithering off: finer photos are matched to the nearest map colour, without dithering. Internal, not API. */
    public PhotoJob withoutDithering() {
        dither = null;
        return this;
    }

    private long nextProgress = started + 5_000_000_000L;

    /** Internal, not API. */
    public int progress(long now) {
        if (now < nextProgress) return -1;
        nextProgress = now + 5_000_000_000L;
        return (int) (100L * (row * width + column) / pixels.length);
    }

    /** Internal, not API. */
    public Location at() { return at.clone(); }
    /** Internal, not API. */
    public Quality quality() { return quality; }
    /** Internal, not API. */
    public int width() { return width; }
    /** Internal, not API. */
    public int height() { return height; }
    /** Internal, not API. */
    public long rays() { return rays; }
    /** Internal, not API. */
    public long nanos() { return nanos; }
    /** Server time of handing the finished photo over (maps, files, album), in the tick it finished. Internal, not API. */
    public long deliverNanos() { return deliverNanos; }
    /** Internal, not API. */
    public int steps() { return steps; }
    /** Internal, not API. */
    public long started() { return started; }

    private int background(double dy) {
        if (nether) return 0x3A0E0E;
        if (end) return 0x14101E;
        return Optics.sky(dy, daylight);
    }

    private static Optics.Face face(BlockFace face) {
        if (face == null) return Optics.Face.UP;
        return switch (face) {
            case UP -> Optics.Face.UP;
            case DOWN -> Optics.Face.DOWN;
            case NORTH, SOUTH -> Optics.Face.NORTH_SOUTH;
            default -> Optics.Face.EAST_WEST;
        };
    }

    /** Renders up to {@code rows} rows; returns true when the photo is complete (and has been handed over). */
    boolean step(int rows, Palette palette) {
        return step(Long.MAX_VALUE, (long) rows * width, palette);
    }

    /**
     * Develops pixels in reading order until {@code maxPixels} are done or {@link System#nanoTime()} passes
     * {@code deadline}; at least one pixel per call. Returns true when the photo is complete (and has been handed over).
     * Internal, not API.
     */
    public boolean step(long deadline, long maxPixels, Palette palette) {
        long begin = System.nanoTime();
        steps++;
        long count = 0;
        try {
            while (row < height && count < maxPixels) {
                develop(column, row, palette);
                count++;
                if (++column == width) {
                    column = 0;
                    row++;
                    if (dither != null) dither.nextRow();
                }
                // A Fine pixel can trace a whole sample grid. Yield before starting another grid.
                if ((quality != Quality.NORMAL || (count & 7) == 0) && System.nanoTime() >= deadline) break;
            }
        } finally {
            nanos += System.nanoTime() - begin;
        }
        if (row < height) return false;
        long handing = System.nanoTime();
        try {
            done.accept(pixels);
        } finally {
            deliverNanos = System.nanoTime() - handing;
        }
        return true;
    }

    /** Pixels developed so far. */
    long developed() { return (long) row * width + column; }

    private void develop(int x, int y, Palette palette) {
        int at = y * width + x;
        // frame pixels need no ray at all
        if (frame.covers(x, y, width, height)) {
            if (dither != null) dither.skip(x);
            pixels[at] = palette.match(frame.color);
            return;
        }
        if (quality == Quality.NORMAL) {
            pixels[at] = palette.match(style.apply(trace(x + 0.5, y + 0.5, 0), x, y, width, height));
            return;
        }
        int rgb = style.apply(fine(x, y), x, y, width, height);
        pixels[at] = dither != null ? dither.pixel(x, rgb, palette) : palette.match(rgb);
    }


    /**
     * Finer qualities: two samples on the diagonal of the pixel first (both part of the n×n grid); where they hit
     * different surfaces or differ in colour, the rest of the n×n grid inside the pixel. Every sample stays inside its
     * pixel, so nothing is smeared into the neighbours.
     */
    private int fine(int x, int y) {
        int n = quality.samples;
        double first = 0.5 / n, last = (n - 0.5) / n;
        int a = trace(x + first, y + first, 1.0);
        long aKey = lastKey;
        int b = trace(x + last, y + last, 1.0);
        int[] colours = new int[n * n];
        colours[0] = a;
        colours[1] = b;
        if (lastKey == aKey && spread(colours, 2) <= AGREE) return Light.average(colours, 2);
        int k = 2;
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            if (i == j && (i == 0 || i == n - 1)) continue;
            colours[k++] = trace(x + (i + 0.5) / n, y + (j + 0.5) / n, 1.0 / n);
        }
        return Light.average(colours, k);
    }

    /** Largest per-channel difference between the colours. Internal, not API. */
    public static int spread(int[] colours, int count) {
        int max = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int lo = 255, hi = 0;
            for (int i = 0; i < count; i++) {
                int v = colours[i] >> shift & 255;
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            max = Math.max(max, hi - lo);
        }
        return max;
    }

    /**
     * Colour seen along the ray through picture point ({@code px}, {@code py}). {@code spacing} is the distance to the
     * next sample in pixels; 0 reads block textures texel by texel (1.22.0), otherwise they are filtered to the area
     * the sample covers. Sets {@link #lastKey}.
     */
    private int trace(double px, double py, double spacing) {
        rays++;
        double[] d = camera.ray(px, py);
        Vector direction = new Vector(d[0], d[1], d[2]);
        int fog = background(d[1]);
        double best = maxDistance;
        int color = -1;
        long key = SKY;
        // Blocks without a map colour (glass, barriers, light blocks) are looked through: continue behind them.
        Vector start = origin.clone();
        double travelled = 0;
        try {
        for (int pass = 0; pass < 6 && travelled < maxDistance; pass++) {
            RayTraceResult hit = world.rayTraceBlocks(start.toLocation(world), direction, maxDistance - travelled, FluidCollisionMode.SOURCE_ONLY, false);
            if (hit == null || hit.getHitBlock() == null) break;
            Block block = hit.getHitBlock();
            Vector position = hit.getHitPosition();
            double distance = position.distance(origin);
            BlockData data = block.getBlockData();
            Color base = data.getMapColor();
            int rgb = base == null ? 0 : base.asRGB();
            if (rgb == 0) {
                travelled = distance + 0.05;
                start = position.clone().add(direction.clone().multiply(0.05));
                // step out of the transparent block so the next trace does not hit it again
                while (start.getBlockX() == block.getX() && start.getBlockY() == block.getY() && start.getBlockZ() == block.getZ() && travelled < maxDistance) {
                    start.add(direction.clone().multiply(0.1));
                    travelled += 0.1;
                }
                continue;
            }
            BlockFace hitFace = hit.getHitBlockFace();
            Block air = hitFace == null ? block : block.getRelative(hitFace);
            // the width the sample covers on a surface facing the camera; a slanted surface (the ground) is filtered
            // only by that narrow side, so it keeps its texture near the camera
            double footprint = spacing > 0 ? camera.pixelWidth(distance) * spacing : 0;
            rgb = textures.sample(data, hitFace, position.getX() - block.getX(), position.getY() - block.getY(), position.getZ() - block.getZ(), rgb, footprint);
            double light = Optics.light(air.getLightFromSky(), air.getLightFromBlocks(), nether || end ? 0.6 : daylight);
            light = Optics.flash(light, distance, flashRange);
            // light sources glow: bright even in a dark cave or on a face turned away from the light (1.25.0)
            if (GeneratedTextures.glows(data.getMaterial())) light = Math.max(light, Math.min(1.5, 0.95 / Optics.face(face(hitFace))));
            color = Optics.shade(rgb, face(hitFace), light, distance, maxDistance, fog);
            best = distance;
            key = ((long) data.getMaterial().hashCode() << 8) | (hitFace == null ? 7 : hitFace.ordinal());
            break;
        }
        } catch (IllegalStateException | UnsupportedOperationException elsewhere) {
            // Folia: the ray reached a part of the world another thread owns; it ends there and shows the sky
            color = -1;
            best = maxDistance;
            key = SKY;
        }
        for (int i = 0; i < targets.size(); i++) {
            Target target = targets.get(i);
            if (target.figure() != null && (clouds || !target.cloud())) {
                var hit=target.figure().hit(origin,direction,best);
                if(hit!=null&&hit.distance()<best) {
                    best=hit.distance();
                    color=Optics.shade(hit.color(),face(hit.face()),Optics.flash(Optics.light(15,0,Math.max(daylight,.5)),best,flashRange),best,maxDistance,fog);
                    key = -1 - i;
                }
                continue;
            }
            RayTraceResult entity = target.box().rayTrace(origin, direction, best);
            if (entity == null) continue;
            double distance = entity.getHitPosition().distance(origin);
            if (distance >= best) continue;
            best = distance;
            color = Optics.shade(target.color(), face(entity.getHitBlockFace()), Optics.light(15, 0, Math.max(daylight, 0.5)), distance, maxDistance, fog);
            key = -1 - i;
        }
        lastKey = key;
        return color < 0 ? fog : color;
    }
}
