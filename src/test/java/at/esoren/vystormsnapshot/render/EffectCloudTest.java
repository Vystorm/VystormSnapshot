package at.esoren.vystormsnapshot.render;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

/** The effect cloud of a mob without a model (1.26.0). Any thread. */
class EffectCloudTest {
    private static final BoundingBox ZOMBIE_SIZE = new BoundingBox(-0.3, 0, -0.3, 0.3, 1.95, 0.3);

    /** Hits of a grid of rays from the front through the cloud, row by row; null where a ray passed. */
    private static PlayerFigure.Hit[][] shoot(EffectCloud cloud, int n) {
        PlayerFigure.Hit[][] hits = new PlayerFigure.Hit[n][n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            double x = -0.5 + (i + 0.5) / n, y = -0.2 + 2.4 * (j + 0.5) / n;
            hits[j][i] = cloud.hit(new Vector(x, y, -5), new Vector(0, 0, 1), 32);
        }
        return hits;
    }

    @Test void givenTheSameMob_whenPhotographedTwice_thenTheCloudIsTheSameAndAnotherMobHasAnother() {
        var first = shoot(new EffectCloud(ZOMBIE_SIZE, 0x5E9A8C, 7), 40);
        var again = shoot(new EffectCloud(ZOMBIE_SIZE, 0x5E9A8C, 7), 40);
        var other = shoot(new EffectCloud(ZOMBIE_SIZE, 0x5E9A8C, 8), 40);
        int differ = 0;
        for (int j = 0; j < 40; j++) for (int i = 0; i < 40; i++) {
            assertEquals(first[j][i] == null, again[j][i] == null);
            if (first[j][i] != null) {
                assertEquals(first[j][i].color(), again[j][i].color());
                assertEquals(first[j][i].distance(), again[j][i].distance(), 1e-12);
            }
            if ((first[j][i] == null) != (other[j][i] == null)) differ++;
        }
        assertTrue(differ > 20, "another mob id scatters the particles elsewhere: " + differ);
    }

    @Test void givenACloud_whenRaysPassThroughItsMiddleAndItsEdge_thenTheMiddleIsDenseTheEdgeThinAndTheBackgroundShows() {
        var hits = shoot(new EffectCloud(ZOMBIE_SIZE, 0x5E9A8C, 3), 40);
        int middle = 0, middleRays = 0, edge = 0, edgeRays = 0;
        for (int j = 0; j < 40; j++) for (int i = 0; i < 40; i++) {
            double x = -0.5 + (i + 0.5) / 40, y = -0.2 + 2.4 * (j + 0.5) / 40;
            boolean centre = Math.abs(x) < 0.12 && Math.abs(y - 0.975) < 0.4;
            boolean rim = Math.abs(x) > 0.28 && Math.abs(x) < 0.4 || Math.abs(y - 0.975) > 0.9 && Math.abs(y - 0.975) < 1.1;
            if (centre) { middleRays++; if (hits[j][i] != null) middle++; }
            if (rim) { edgeRays++; if (hits[j][i] != null) edge++; }
            if (Math.abs(x) > 0.46 || y < -0.05 || y > 2.25) assertNull(hits[j][i], "nothing far outside the box");
        }
        double dense = middle / (double) middleRays, thin = edge / (double) edgeRays;
        assertTrue(dense > 0.6, "middle " + dense);
        assertTrue(thin < dense / 2, "edge " + thin + " against middle " + dense);
        assertTrue(middle < middleRays || thin < 0.5, "the background shows through somewhere");
    }

    @Test void givenACloud_whenHit_thenItsColoursAreShadesOfTheMobColourAndTheHitIsInsideTheRay() {
        int[] palette = EffectCloud.palette(0x5E9A8C);
        Set<Integer> allowed = Set.of(palette[0], palette[1], palette[2], palette[3]);
        assertEquals(0x5E9A8C, palette[1]);
        var cloud = new EffectCloud(ZOMBIE_SIZE, 0x5E9A8C, 11);
        int found = 0;
        for (var row : shoot(cloud, 30)) for (var hit : row) if (hit != null) {
            found++;
            assertTrue(allowed.contains(hit.color()), Integer.toHexString(hit.color()));
            assertTrue(hit.distance() > 4.5 && hit.distance() < 5.5, "distance " + hit.distance());
        }
        assertTrue(found > 50);
        assertNull(cloud.hit(new Vector(0, 1, -5), new Vector(0, 0, 1), 4.5), "a wall in front hides it");
        assertNull(cloud.hit(new Vector(0, 1, -5), new Vector(0, 0, -1), 32), "behind the camera");
    }
}
