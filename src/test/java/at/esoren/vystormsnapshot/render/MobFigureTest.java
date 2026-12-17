package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Style;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.EntityType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Mob figures (1.26.0): the ray test, the textures on the faces, and the coloured block when a mob has no model. Any thread. */
class MobFigureTest {
    @TempDir Path dir;

    /** One face facing +z at z 0.5: x -0.5..0.5, y 0..1, the texture's full width and height. */
    private static MobModels.Mesh square() throws Exception {
        String text = "model square 1\nquad -0.5 1 0.5 0 0  0.5 1 0.5 1 0  0.5 0 0.5 1 1  -0.5 0 0.5 0 1\n".replace("  ", " ");
        return MobModels.parse(new StringReader(text)).get("square");
    }

    /** 2x2 texture made here: left half red, right half see-through. */
    private static SurfaceTexture halfRed() {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFFCC2020);
        image.setRGB(0, 1, 0xFFCC2020);
        image.setRGB(1, 0, 0x00000000);
        image.setRGB(1, 1, 0x00000000);
        return new SurfaceTexture(image);
    }

    @Test void givenAFace_whenARayHitsIt_thenTheTexelThereIsTheColourAndSeeThroughTexelsLetTheRayPass() throws Exception {
        var layer = new MobFigure.Layer(square(), new SurfaceTexture[]{halfRed()}, new int[]{0xFFFFFF});
        MobFigure figure = new MobFigure(List.of(layer), new Vector(10, 64, 10), 0, 1);
        var hit = figure.hit(new Vector(9.75, 64.5, 15), new Vector(0, 0, -1), 50);
        assertNotNull(hit);
        assertEquals(0xCC2020, hit.color());
        assertEquals(4.5, hit.distance(), 1e-9);
        assertEquals(BlockFace.SOUTH, hit.face());
        assertNull(figure.hit(new Vector(10.25, 64.5, 15), new Vector(0, 0, -1), 50), "the see-through half");
        assertNull(figure.hit(new Vector(9.75, 64.5, 15), new Vector(0, 0, -1), 3), "farther than the limit");
        assertNull(figure.hit(new Vector(9.75, 66.5, 15), new Vector(0, 0, -1), 50), "above the face");
    }

    @Test void givenATurnedAndScaledFigure_whenHit_thenTheFaceTurnedWithTheMobAndShrankWithIt() throws Exception {
        var layer = new MobFigure.Layer(square(), new SurfaceTexture[]{halfRed()}, new int[]{0xFFFFFF});
        // yaw 90: the mob looks west (-x), so its front face lies at x = -0.5
        MobFigure turned = new MobFigure(List.of(layer), new Vector(0, 0, 0), 90, 1);
        var hit = turned.hit(new Vector(-5, 0.5, -0.25), new Vector(1, 0, 0), 50);
        assertNotNull(hit);
        assertEquals(4.5, hit.distance(), 1e-9);
        assertEquals(BlockFace.WEST, hit.face());
        MobFigure half = new MobFigure(List.of(layer), new Vector(0, 0, 0), 0, 0.5);
        var small = half.hit(new Vector(-0.1, 0.25, 5), new Vector(0, 0, -1), 50);
        assertNotNull(small);
        assertEquals(4.75, small.distance(), 1e-9);
        assertNull(half.hit(new Vector(-0.1, 0.75, 5), new Vector(0, 0, -1), 50), "above the half-size face");
    }

    @Test void givenTwoTexturesAndATint_whenPainted_thenTheUpperIsLaidOverTheLowerAndTheTintMultiplies() {
        BufferedImage white = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        white.setRGB(0, 0, 0xFFFFFFFF);
        BufferedImage clear = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        var tinted = new MobFigure.Layer(null, new SurfaceTexture[]{new SurfaceTexture(white)}, new int[]{0xF9801D});
        assertEquals(0xFFF9801D, MobFigure.paint(tinted, 0.5, 0.5));
        var overlay = new MobFigure.Layer(null, new SurfaceTexture[]{new SurfaceTexture(white), new SurfaceTexture(clear)}, new int[]{0xFFFFFF, 0xFFFFFF});
        assertEquals(0xFFFFFFFF, MobFigure.paint(overlay, 0.5, 0.5), "a clear overlay changes nothing");
    }

    @Test void givenTheRealModels_whenLoaded_thenEachHasFacesAndTheSizeOfItsMob() {
        assertTrue(MobModels.all().size() >= 45, "models: " + MobModels.all().size());
        for (var entry : MobModels.all().entrySet()) assertTrue(entry.getValue().count() >= 6, entry.getKey());
        assertHeight("cow", 1.3, 1.6);
        assertHeight("zombie", 1.9, 2.1);
        assertHeight("chicken", 0.7, 1.0);
        assertHeight("spider", 0.7, 0.9);
        assertHeight("creeper", 1.5, 1.7);
        assertHeight("enderman", 2.7, 2.95);
        assertHeight("iron_golem", 2.6, 2.8);
        assertHeight("witch", 2.4, 2.7);
        assertHeight("pillager", 1.9, 2.1);
        assertHeight("fox", 0.6, 0.8);
        assertHeight("ghast", 3.9, 4.2);
        assertTrue(MobModels.get("squid").min()[1] < -1, "squids hang below their body");
    }

    private static void assertHeight(String model, double low, double high) {
        double top = MobModels.get(model).max()[1];
        assertTrue(top > low && top < high, model + " is " + top + " high");
        assertTrue(model.equals("ghast") || MobModels.get(model).min()[1] > -0.07, model + " stands on the ground");
    }

    // ------------------------------------------------------------------ in a photo

    private static byte[] png(int argb) throws Exception {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) image.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** A textures.zip made here: one block texture and a cow texture (both plain colours, no Minecraft file). */
    private Path pack() throws Exception {
        Path zip = dir.resolve("textures.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/block/test.png"));
            out.write(png(0xFF808080));
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/entity/cow/cow_temperate.png"));
            out.write(png(0xFF3366CC));
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/entity/enderman/enderman.png"));
            out.write(png(0xFF101010));
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/entity/enderman/enderman_eyes.png"));
            out.write(png(0x00000000));
            out.putNextEntry(new ZipEntry("assets/minecraft/textures/entity/guardian.png"));
            out.write(png(0xFF5E9A8C));
        }
        return zip;
    }

    private static Cow cow(World world) {
        Cow cow = mock(Cow.class);
        when(cow.getType()).thenReturn(EntityType.COW);
        when(cow.isAdult()).thenReturn(true);
        when(cow.getLocation()).thenReturn(new Location(world, 0.5, 64, 3, 180, 0));
        when(cow.getBoundingBox()).thenReturn(new BoundingBox(0.05, 64, 2.55, 0.95, 65.4, 3.45));
        return cow;
    }

    private static List<?> targets(PhotoJob job) throws Exception {
        var field = PhotoJob.class.getDeclaredField("targets");
        field.setAccessible(true);
        return (List<?>) field.get(job);
    }

    private static Object figureOf(Object target) throws Exception {
        var accessor = target.getClass().getDeclaredMethod("figure");
        accessor.setAccessible(true);
        return accessor.invoke(target);
    }

    private static boolean cloudsOn(PhotoJob job) throws Exception {
        var field = PhotoJob.class.getDeclaredField("clouds");
        field.setAccessible(true);
        return field.getBoolean(job);
    }

    @Test void givenMobTexturesInTheZip_whenAPhotoIsTaken_thenACowIsItsModelAndAMobWithoutModelIsACloud() throws Exception {
        BlockTextures textures = BlockTextures.load(pack());
        assertEquals(1, textures.size());
        assertEquals(3, textures.entityCount(), "only the mob textures photos use are read");
        World world = mock(World.class);
        Cow cow = cow(world);
        Enderman enderman = mock(Enderman.class);
        when(enderman.getType()).thenReturn(EntityType.ENDERMAN);
        when(enderman.getBoundingBox()).thenReturn(new BoundingBox(2, 64, 2, 2.6, 66.9, 2.6));
        Location eye = new Location(world, 0.5, 65, 0, 0, 0);
        Guardian guardian = mock(Guardian.class);
        when(guardian.getType()).thenReturn(EntityType.GUARDIAN);
        when(guardian.getBoundingBox()).thenReturn(new BoundingBox(-2, 64, 2, -1.15, 64.85, 2.85));
        when(enderman.getLocation()).thenReturn(new Location(world, 2.3, 64, 2.3, 0, 0));
        when(world.getNearbyEntities(eye, 32, 32, 32)).thenReturn(List.of(cow, enderman, guardian));

        PhotoJob job = new PhotoJob(eye, null, null, 70, 32, 1, 1, 0, Style.COLOR, Style.Frame.NONE, textures, null, pixels -> {});
        List<?> targets = targets(job);
        assertEquals(3, targets.size());
        Object cowFigure = figureOf(targets.get(0));
        assertInstanceOf(MobFigure.class, cowFigure);
        assertInstanceOf(MobFigure.class, figureOf(targets.get(1)), "the enderman has its model since the second round");
        assertInstanceOf(EffectCloud.class, figureOf(targets.get(2)), "a guardian has no model: an effect cloud");
        assertTrue(cloudsOn(job));
        var hit = ((MobFigure) cowFigure).hit(eye.toVector(), new Vector(0, 0, 1), 32);
        assertNotNull(hit, "the camera looks at the cow");
        assertEquals(0x3366CC, hit.color(), "the cow texture from the zip");

        PhotoJob plain = new PhotoJob(eye, null, null, 70, 32, 1, 1, 0, Style.COLOR, Style.Frame.NONE, BlockTextures.EMPTY, null, pixels -> {});
        assertInstanceOf(EffectCloud.class, figureOf(targets(plain).get(0)), "no mob textures: the cow is an effect cloud");
        PhotoJob off = new PhotoJob(eye, null, null, 70, 32, 1, 1, 0, Style.COLOR, Style.Frame.NONE, textures.withoutEntities(), null, pixels -> {})
                .withoutMobClouds();
        assertInstanceOf(EffectCloud.class, figureOf(targets(off).get(0)));
        assertFalse(cloudsOn(off), "rendering.mob-models off: the cloud is not drawn, the coloured block is");
    }

    @Test void givenAMobWhoseGettersFail_whenAPhotoIsTaken_thenItIsACloudAndThePhotoGoesOn() throws Exception {
        BlockTextures textures = BlockTextures.load(pack());
        World world = mock(World.class);
        Cow cow = cow(world);
        when(cow.getLocation()).thenThrow(new IllegalStateException("not on this thread"));
        Location eye = new Location(world, 0.5, 65, 0, 0, 0);
        when(world.getNearbyEntities(eye, 32, 32, 32)).thenReturn(List.of(cow));
        PhotoJob job = new PhotoJob(eye, null, null, 70, 32, 1, 1, 0, Style.COLOR, Style.Frame.NONE, textures, null, pixels -> {});
        assertEquals(1, targets(job).size());
        assertInstanceOf(EffectCloud.class, figureOf(targets(job).get(0)));
    }
}
