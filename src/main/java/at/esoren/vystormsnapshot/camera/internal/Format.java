package at.esoren.vystormsnapshot.camera.internal;

import java.util.Locale;
import org.bukkit.Location;

/** Photo formats (maps across × down), tile slicing, selfie position and compass words. Pure where possible. Any thread. Internal, not API. */
public final class Format {
    private Format() {}

    /** "2x1" → {2, 1}; null for anything else or sizes outside 1..8. Internal, not API. */
    public static int[] parse(String text) {
        if (text == null) return null;
        String[] parts = text.trim().toLowerCase(Locale.ROOT).split("x", -1);
        if (parts.length != 2) return null;
        try {
            int w = Integer.parseInt(parts[0]), h = Integer.parseInt(parts[1]);
            return w >= 1 && w <= 8 && h >= 1 && h <= 8 ? new int[]{w, h} : null;
        } catch (NumberFormatException wrong) {
            return null;
        }
    }

    /** The 128×128 pixels of map ({@code tx}, {@code ty}) out of a picture {@code width} pixels wide. Internal, not API. */
    public static byte[] tile(byte[] pixels, int width, int tx, int ty) {
        byte[] out = new byte[Optics.SIZE * Optics.SIZE];
        for (int y = 0; y < Optics.SIZE; y++)
            System.arraycopy(pixels, (ty * Optics.SIZE + y) * width + tx * Optics.SIZE, out, y * Optics.SIZE, Optics.SIZE);
        return out;
    }


    /** Self-timer choices from the config: 0..30 seconds, duplicates and invalid values dropped, sorted; never empty. Internal, not API. */
    public static java.util.List<Integer> timers(java.util.List<Integer> configured) {
        java.util.TreeSet<Integer> set = new java.util.TreeSet<>();
        for (Integer seconds : configured) if (seconds != null && seconds >= 0 && seconds <= 30) set.add(seconds);
        if (set.isEmpty()) set.add(0);
        return java.util.List.copyOf(set);
    }
    /** Camera three blocks in front of the face, looking back at the player. Internal, not API. */
    public static Location selfie(Location eye) {
        var forward = eye.getDirection().setY(0).normalize();
        double distance = 3;
        if (eye.getWorld() != null) {
            var hit = eye.getWorld().rayTraceBlocks(eye, forward, distance, org.bukkit.FluidCollisionMode.NEVER, true);
            if (hit != null) distance = Math.max(0, hit.getHitPosition().distance(eye.toVector()) - 0.2);
        }
        Location at = eye.clone().add(forward.multiply(distance));
        at.setYaw(eye.getYaw() + 180);
        at.setPitch(Math.clamp(-eye.getPitch(), -30, 30));
        return at;
    }

    /** Yaw → N, NE, E … (Minecraft: yaw 0 = south). Internal, not API. */
    public static String facing(float yaw) {
        String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        return names[Math.floorMod(Math.round(yaw / 45f), 8)];
    }
}
