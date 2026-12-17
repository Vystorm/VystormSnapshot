package at.esoren.vystormsnapshot.photo.storage;

import at.esoren.vystormsnapshot.camera.internal.Optics;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

/**
 * Photos are kept as plain 128×128 PNG files ({@code photos/<map id>.png}), so admins can look at, back up or publish
 * them. The map colour indices are rebuilt from the PNG on load.
 * Any thread. Internal, not API.
 */
public final class PhotoStore {
    /** Writes file contents atomically. Any thread. Internal, not API. */
    public interface Writer { void write(Path file, byte[] contents) throws IOException; }

    private final Path folder;
    private final Writer files;

    /** Internal, not API. */
    public PhotoStore(Path folder, Writer files) { this.folder = folder; this.files = files; }

    /** Internal, not API. */
    public Path file(int mapId) {
        Path active = folder.resolve(mapId + ".png");
        if (Files.isRegularFile(active)) return active;
        Path archived = folder.resolve("archive").resolve(mapId + ".png");
        return Files.isRegularFile(archived) ? archived : active;
    }

    /** Internal, not API. */
    public void archive(List<Integer> maps) throws IOException {
        Path archive = Files.createDirectories(folder.resolve("archive"));
        for (int id : maps) {
            Path active = folder.resolve(id + ".png"), target = archive.resolve(id + ".png");
            if (!Files.isRegularFile(active) && Files.isRegularFile(target)) continue;
            Files.move(active, target);
        }
    }

    /** Writes the photo; {@code toRgb} turns a map colour index into 0xRRGGBB. Internal, not API. */
    public void save(int mapId, byte[] pixels, IntUnaryOperator toRgb) throws IOException {
        Files.createDirectories(folder);
        BufferedImage image = new BufferedImage(Optics.SIZE, Optics.SIZE, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < pixels.length; i++) image.setRGB(i % Optics.SIZE, i / Optics.SIZE, toRgb.applyAsInt(pixels[i]));
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", png)) throw new IOException("No PNG writer available");
        files.write(file(mapId), png.toByteArray());
    }

    /** Writes photos one after the other off the server thread (1.23.0); created on first use. */
    private java.util.concurrent.ExecutorService writer;

    /**
     * Queues the photo to be written by a background thread, so a big photo of many maps does not stop the server
     * while its PNG files are encoded and written (36 maps took about 2 s in one tick before). The map shows the photo
     * from memory at once; the file is only read again after a restart. {@link #close} waits for the queue.
     * Internal, not API.
     */
    public synchronized java.util.concurrent.CompletableFuture<Boolean> saveLater(int mapId, byte[] pixels, IntUnaryOperator toRgb, Consumer<Exception> failed) {
        if (writer == null) writer = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "snapshot-photo-writer");
            thread.setDaemon(true);
            return thread;
        });
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                save(mapId, pixels, toRgb);
                return true;
            } catch (Exception failure) {
                failed.accept(failure);
                return false;
            }
        }, writer);
    }

    /** Waits up to {@code millis} for queued photos to be written; true when none is left. Internal, not API. */
    public synchronized boolean close(long millis) {
        if (writer == null) return true;
        writer.shutdown();
        try {
            return writer.awaitTermination(millis, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            writer = null;
        }
    }

    /** RGB values of a stored photo (row by row), or null if there is none or it is not 128×128. Internal, not API. */
    public int[] load(int mapId) throws IOException {
        Path file = file(mapId);
        if (!Files.exists(file)) return null;
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null || image.getWidth() != Optics.SIZE || image.getHeight() != Optics.SIZE) return null;
        int[] rgb = new int[Optics.SIZE * Optics.SIZE];
        for (int i = 0; i < rgb.length; i++) rgb[i] = image.getRGB(i % Optics.SIZE, i / Optics.SIZE) & 0xFFFFFF;
        return rgb;
    }

    /**
     * Map colour indices of a stored photo, read from the PNG only when the supplier is asked (a player sees the map);
     * null if the file is missing, not 128×128 or unreadable ({@code onFailure} hears about read errors).
     * Internal, not API.
     */
    public Supplier<byte[]> later(int mapId, IntUnaryOperator match, Consumer<IOException> onFailure) {
        return () -> {
            try {
                int[] rgb = load(mapId);
                if (rgb == null) return null;
                byte[] pixels = new byte[rgb.length];
                for (int i = 0; i < rgb.length; i++) pixels[i] = (byte) match.applyAsInt(rgb[i]);
                return pixels;
            } catch (IOException failure) {
                onFailure.accept(failure);
                return null;
            }
        };
    }

    /** Internal, not API. */
    public List<Integer> ids() throws IOException {
        java.util.Set<Integer> out = new java.util.LinkedHashSet<>();
        for (Path directory : List.of(folder, folder.resolve("archive"))) {
            if (!Files.isDirectory(directory)) continue;
            try (var files = Files.list(directory)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString();
                    if (!name.endsWith(".png")) continue;
                    try { out.add(Integer.parseInt(name.substring(0, name.length() - 4))); } catch (NumberFormatException ignored) { }
                }
            }
        }
        return List.copyOf(out);
    }

    /** Small RGB preview, assembled in wall order without holding every full-size tile in memory. Internal, not API. */
    public int[][] preview(List<Integer> maps, int across) throws IOException {
        int down = maps.size() / across;
        int width = Math.max(1, Math.min(40, 32 * across / down));
        int height = Math.max(1, Math.min(24, width * down / across));
        int[][] image = new int[height][width];
        for (int tile = 0; tile < maps.size(); tile++) {
            int[] rgb = load(maps.get(tile));
            if (rgb == null) throw new IOException("Missing map " + maps.get(tile));
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                int px = x * across * Optics.SIZE / width, py = y * down * Optics.SIZE / height;
                if (py / Optics.SIZE * across + px / Optics.SIZE == tile)
                    image[y][x] = rgb[(py % Optics.SIZE) * Optics.SIZE + px % Optics.SIZE];
            }
        }
        return image;
    }
}
