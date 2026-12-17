package at.esoren.vystormsnapshot.render;

import at.esoren.vystormsnapshot.camera.internal.Optics;

import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

/**
 * Draws a finished photo onto its map once; the canvas keeps it from then on. A stored photo is read from its PNG only
 * when a player first sees the map, and the pixels are let go after drawing, so photos nobody looks at during an uptime
 * cost no memory and no start-up time.
 * Server thread only. Internal, not API.
 */
public final class PhotoRenderer extends MapRenderer {
    private Supplier<byte[]> source;
    private boolean drawn;
    private long retryAt;
    private final java.util.function.LongSupplier clock;


    /** Internal, not API. */
    public PhotoRenderer(byte[] pixels) {
        this(() -> pixels);
    }

    /** A failed read retains the supplier so a repaired image can be drawn on a later visit. Internal, not API. */
    public PhotoRenderer(Supplier<byte[]> source) {
        this(source, System::currentTimeMillis);
    }

    /** Internal, not API. */
    public PhotoRenderer(Supplier<byte[]> source, java.util.function.LongSupplier clock) {
        super(false);
        this.source = source;
        this.clock = clock;
    }

    @Override
    @SuppressWarnings({"deprecation", "removal"})
    public void render(MapView map, MapCanvas canvas, Player player) {
        if (drawn) return;
        long now = clock.getAsLong();
        if (now < retryAt) return;
        byte[] pixels = source.get();
        if (pixels == null) {
            retryAt = now + 30_000;
            return;
        }
        source = null;
        drawn = true;
        for (int i = 0; i < pixels.length; i++) canvas.setPixel(i % Optics.SIZE, i / Optics.SIZE, pixels[i]);
    }
}
