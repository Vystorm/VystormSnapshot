package at.esoren.vystormsnapshot.camera.internal;

import at.esoren.vystormsnapshot.photo.storage.PhotoStore;
import at.esoren.vystormsnapshot.render.Dither;
import at.esoren.vystormsnapshot.render.Light;
import at.esoren.vystormsnapshot.render.Palette;
import at.esoren.vystormsnapshot.render.PhotoJob;
import at.esoren.vystormsnapshot.render.SurfaceTexture;
import at.esoren.vystormsnapshot.ui.CameraMenu;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 1.23.0 photo quality: levels, the per-photo cap, linear-light averages, texture filtering, dithering, menu slots. Any thread. */
class PhotoQualityTest {
    @Test void levelsParseAndListKeepTheConfiguredOrder() {
        assertEquals(Quality.FINEST, Quality.parse(" Finest "));
        assertNull(Quality.parse("ultra"));
        assertEquals(List.of(Quality.FINE, Quality.NORMAL), Quality.list(List.of("fine", "bogus", "normal", "fine")));
        assertEquals(List.of(Quality.NORMAL), Quality.list(List.of("bogus")), "never empty");
    }

    @Test void bigPhotosAreTakenOneLevelLowerUntilTheyFitTheCap() {
        long map = 128 * 128;
        assertEquals(Quality.FINEST, Quality.fitting(Quality.FINEST, map, 1_048_576));
        // 4x4 maps: fine = 1,048,576 samples fits exactly, finer does not
        assertEquals(Quality.FINE, Quality.fitting(Quality.FINEST, 16 * map, 1_048_576));
        assertEquals(Quality.NORMAL, Quality.fitting(Quality.FINE, 64 * map, 1_048_576));
        assertEquals(Quality.NORMAL, Quality.fitting(Quality.NORMAL, 64 * map, 1), "never below normal");
    }

    @Test void averagesAreTakenInLinearLight() {
        // half black, half white is the grey of 50 % light (188), not 128
        assertEquals(0xBCBCBC, Light.average(new int[]{0x000000, 0xFFFFFF}, 2));
        assertEquals(0x336699, Light.average(new int[]{0x336699, 0x336699, 0x336699}, 3));
        for (int c = 0; c < 256; c++) assertEquals(c, Light.srgb(Light.linear(c)), "round trip " + c);
    }

    @Test void cameraRaysMatchThePixelMiddlesOf122() {
        var camera = new Optics.Camera(37, -12, 70, 256, 128);
        for (int[] p : new int[][]{{0, 0}, {255, 127}, {100, 31}}) {
            double[] old = Optics.ray(37, -12, 70, p[0], p[1], 256, 128);
            assertArrayEquals(old, camera.ray(p[0] + 0.5, p[1] + 0.5), 0, "pixel middles give the very same ray");
        }
        assertEquals(2 * Math.tan(Math.toRadians(35)) / 256 * 10, camera.pixelWidth(10), 1e-12);
    }

    @Test void farTexturesAreAveragedNearOnesStayTexelSharp() {
        BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) image.setRGB(x, y, (x + y) % 2 == 0 ? 0xFF000000 : 0xFFFFFFFF);
        SurfaceTexture texture = new SurfaceTexture(image);
        assertEquals(0xFF000000, texture.sample(0.1, 0.1, 1) , "a sample smaller than two texels reads the texel");
        assertEquals(texture.sample(0.1, 0.1), texture.sample(0.1, 0.1, 0));
        int far = texture.sample(0.1, 0.1, 64);
        assertEquals(0xFF, far >>> 24);
        assertEquals(0xBC, far & 0xFF, "a far sample is the linear-light average of the checker");
        int between = texture.sample(0.6, 0.1, 3) & 0xFF;
        assertTrue(between > 0 && between < 0xFF, "in between, mip levels are blended: " + between);
    }

    @Test void ditheringPassesOnlyAGentleShareOfTheErrorAndSkipsFrames() {
        // a two-colour palette: black and white, matched by brightness
        Palette palette = new Palette(rgb -> (rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255) >= 3 * 128 ? 1 : 0, i -> i == 1 ? 0xFFFFFF : 0x000000);
        Dither dither = new Dither(8);
        int whites = 0;
        for (int x = 0; x < 8; x++) whites += dither.pixel(x, 0x707070, palette);
        assertTrue(whites == 0, "a dark grey the palette cannot show stays black: the own error passed on is capped");
        Dither flat = new Dither(16);
        int flatLight = 0;
        for (int y = 0; y < 4; y++) { for (int x = 0; x < 16; x++) flatLight += flat.pixel(x, 0x7D7D7D, palette); flat.nextRow(); }
        assertEquals(0, flatLight, "a smooth area (a sky) passes no error on: one calm colour instead of speckles");
        Dither textured = new Dither(16);
        int light = 0;
        for (int y = 0; y < 4; y++) { for (int x = 0; x < 16; x++) light += textured.pixel(x, ((x + y) & 1) == 0 ? 0x7D7D7D : 0x6D6D6D, palette); textured.nextRow(); }
        assertTrue(light > 0 && light < 64, "where the picture has detail the pattern still mixes both colours: " + light);
        assertEquals(0f, Dither.share(Dither.CALM));
        assertEquals(1f, Dither.share(Dither.ACTIVE));
        assertEquals(0.5f, Dither.share((Dither.CALM + Dither.ACTIVE) / 2));
        Dither framed = new Dither(4);
        framed.pixel(0, 0x7F7F7F, palette);
        framed.skip(1);
        assertEquals(0, framed.pixel(2, 0x7D7D7D, palette), "a frame pixel passes no error on");
    }

    @Test void errorFromAnEdgeDoesNotSpeckleTheCalmAreaNextToIt() {
        // T-203: the horizon of a Fine photo got stray dots and a second shifted line in the smooth water below it,
        // because calm pixels took in the error their detailed neighbours passed on.
        Palette palette = new Palette(rgb -> (rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255) >= 3 * 128 ? 1 : 0, i -> i == 1 ? 0xFFFFFF : 0x000000);
        Dither dither = new Dither(16);
        int strays = 0, detail = 0;
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 16; x++) {
                int rgb = x < 8 ? (((x + y) & 1) == 0 ? 0x7D7D7D : 0x6D6D6D) : 0x7D7D7D;
                int index = dither.pixel(x, rgb, palette);
                if (x >= 9) strays += index; else if (x < 8) detail += index;
            }
            dither.nextRow();
        }
        assertEquals(0, strays, "the smooth area beside the detail keeps its one nearest colour");
        assertTrue(detail > 0, "the detailed area itself is still dithered: " + detail);
    }

    @Test void fineMatchingUsesSixBitsPerChannelAndCachesIt() {
        int[] calls = {0};
        Palette palette = new Palette(rgb -> { calls[0]++; return rgb >> 16 & 255; }, i -> i << 16);
        assertEquals((byte) 0x82, palette.matchFine(0x81, 0, 0), "the middle of the 6-bit cell is matched");
        palette.matchFine(0x80, 1, 2);
        assertEquals(1, calls[0], "same cell, matched once");
        assertEquals(0x420000, palette.shown((byte) 0x42));
    }

    @Test void qualityChoicesGetTheirOwnMenuRow() {
        var slots = CameraMenu.layout(List.of(Style.COLOR), List.of("1x1"), List.of(Style.Frame.NONE), List.of(0), List.of(Quality.NORMAL, Quality.FINE, Quality.FINEST), false);
        assertEquals("quality:normal", slots.get(36));
        assertEquals("quality:fine", slots.get(37));
        assertEquals("quality:finest", slots.get(38));
        assertNull(CameraMenu.layout(List.of(Style.COLOR), List.of("1x1"), List.of(Style.Frame.NONE), List.of(0), List.of(Quality.FINE), false).get(36),
                "a single level is not offered");
    }

    @Test void photosAreWrittenInTheBackgroundAndCloseWaitsForThem(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
        PhotoStore store = new PhotoStore(folder, Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT::write);
        byte[] pixels = new byte[Optics.SIZE * Optics.SIZE];
        pixels[5] = 1;
        List<Exception> failures = new java.util.concurrent.CopyOnWriteArrayList<>();
        for (int id = 0; id < 12; id++) store.saveLater(id, pixels.clone(), i -> i == 1 ? 0xFF0000 : 0x000000, failures::add);
        assertTrue(store.close(30_000), "close waits until the queue is written");
        assertTrue(failures.isEmpty(), failures.toString());
        for (int id = 0; id < 12; id++) assertEquals(0xFF0000, store.load(id)[5]);
        assertEquals(12, store.ids().size());
        assertTrue(store.close(10), "closing again is harmless");
    }

    @Test void pixelSpreadComparesEachChannel() {
        assertEquals(0, PhotoJob.spread(new int[]{0x102030, 0x102030}, 2));
        assertEquals(0x30, PhotoJob.spread(new int[]{0x102030, 0x105030, 0xFFFFFF}, 2), "only the first two count");
    }
}
