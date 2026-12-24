package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Small preview images for the cape library: the back of the cape for real cape textures, the picture
 * itself for anything else. Decoded on a background thread, uploaded on the render thread.
 */
public final class CapeThumbnails {
    public static final int WIDTH = 40, HEIGHT = 64;
    public record Thumb(Identifier texture, String label) {}

    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "FellesVisuals cape thumbnails");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<Path, Thumb> READY = new HashMap<>();
    /** The current request for each file. A picture from an older request, made before the file was changed or removed, is dropped. */
    private static final Map<Path, Object> PENDING = new HashMap<>();
    private static final ConcurrentLinkedQueue<Object[]> UPLOADS = new ConcurrentLinkedQueue<>();
    private static int counter;

    private CapeThumbnails() {}

    /** The thumbnail for a file, or null while it is being made. Call on the render thread. */
    public static Thumb get(Path file) {
        upload();
        Thumb thumb = READY.get(file);
        if (thumb != null || PENDING.containsKey(file)) return thumb;
        Object request = new Object();
        PENDING.put(file, request);
        DECODER.execute(() -> {
            try {
                CapeImages.Picture picture = CapeImages.read(file);
                CapeFormat layout = picture.gif() ? null : CapeFormat.classify(picture.width(), picture.height());
                int[] src = picture.frames().getFirst();
                int sw = picture.width(), sx = 0, sy = 0, cw = picture.width(), ch = picture.height();
                String label;
                if (layout != null && layout.valid()) {
                    // The outside of the cape (what people see behind you): 1..11 x 1..17 in 64x32 units.
                    float unit = layout.kind() == CapeFormat.Kind.CLASSIC ? layout.frameWidth() / 22f : layout.frameWidth() / 64f;
                    sx = Math.round(unit); sy = Math.round(unit); cw = Math.round(10 * unit); ch = Math.round(16 * unit);
                    label = layout.kind() == CapeFormat.Kind.ANIMATED ? "Animated cape" : "Cape";
                } else label = picture.video() ? "Video · " + picture.frames().size() + " frames" : picture.gif() ? "GIF · " + picture.frames().size() + " frames" : "Picture";
                int[] out = new int[WIDTH * HEIGHT];
                for (int y = 0; y < HEIGHT; y++)
                    for (int x = 0; x < WIDTH; x++) {
                        int px = sx + Math.min(cw - 1, x * cw / WIDTH), py = sy + Math.min(ch - 1, y * ch / HEIGHT);
                        out[y * WIDTH + x] = src[py * sw + px] | 0xFF000000;
                    }
                UPLOADS.add(new Object[] {file, out, label, request});
            } catch (Exception error) {
                UPLOADS.add(new Object[] {file, null, "Unreadable", request});
            }
        });
        return null;
    }

    private static void upload() {
        Object[] job;
        while ((job = UPLOADS.poll()) != null) {
            Path file = (Path) job[0];
            if (!PENDING.remove(file, job[3])) continue;
            int[] pixels = (int[]) job[1];
            Identifier id = Identifier.fromNamespaceAndPath("fellesvisuals", "cape_thumb/" + (counter++));
            if (pixels != null) {
                NativeImage image = new NativeImage(WIDTH, HEIGHT, false);
                for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) image.setPixel(x, y, pixels[y * WIDTH + x]);
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Cape thumbnail", image));
            }
            READY.put(file, new Thumb(pixels == null ? null : id, (String) job[2]));
        }
    }

    /** Forget a thumbnail (file renamed, deleted or replaced). */
    public static void forget(Path file) {
        Thumb thumb = READY.remove(file);
        PENDING.remove(file);
        if (thumb != null && thumb.texture() != null) Minecraft.getInstance().getTextureManager().release(thumb.texture());
    }
}
