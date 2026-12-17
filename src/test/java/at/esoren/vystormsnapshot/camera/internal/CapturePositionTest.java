package at.esoren.vystormsnapshot.camera.internal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Checks camera coordinate parsing. Any thread. */
class CapturePositionTest {
    private static String[] args() {
        return new String[]{"capture", "spawn", "-1.25", "64.5", "1e2", "450", "-95"};
    }

    @Test void givenFractionalCoordinates_whenParsed_thenPreservesOrderAndPrecision() {
        var eye = CapturePosition.parse(args());
        assertEquals(-1.25, eye.x());
        assertEquals(64.5, eye.y());
        assertEquals(100, eye.z());
    }

    @Test void givenUnusualAngles_whenParsed_thenDoesNotNormalizeThem() {
        var eye = CapturePosition.parse(args());
        assertEquals(450f, eye.yaw());
        assertEquals(-95f, eye.pitch());
    }

    @Test void givenInvalidNumber_whenParsed_thenRejectsCapture() {
        var values = args();
        values[2] = "west";
        assertThrows(NumberFormatException.class, () -> CapturePosition.parse(values));
    }

    @Test void givenNonFiniteCoordinate_whenParsed_thenRejectsEachAxis() {
        var values = args();
        for (int i = 2; i <= 4; i++) {
            values[i] = "NaN";
            assertThrows(NumberFormatException.class, () -> CapturePosition.parse(values));
            values[i] = "0";
        }
    }

    @Test void givenOverflowingAngle_whenParsed_thenRejectsFloatInfinity() {
        var values = args();
        values[5] = "1e50";
        assertThrows(NumberFormatException.class, () -> CapturePosition.parse(values));
    }

    @Test void givenInfinitePitch_whenParsed_thenRejectsCapture() {
        var values = args();
        values[6] = "-Infinity";
        assertThrows(NumberFormatException.class, () -> CapturePosition.parse(values));
    }
}
