package dev.felle.visuals.cosmetics.hat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * Reads hat models: Blockbench projects (.bbmodel), OBJ with its MTL and textures, and glTF (.gltf or .glb).
 * Pure Java (Gson, ImageIO), so the readers are testable without Minecraft.
 */
public final class HatFormats {
    static final long MAX_FILE_BYTES = 64L << 20;
    static final int MAX_IMAGE_SIDE = 8192;

    /** ARGB pixels, row by row from the top. */
    public record Image(int[] argb, int width, int height) {}

    private HatFormats() {}

    public static boolean supported(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".bbmodel") || name.endsWith(".obj") || name.endsWith(".gltf") || name.endsWith(".glb");
    }

    /** The format's name for menus, e.g. "Blockbench". */
    public static String label(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".bbmodel")) return "Blockbench";
        if (name.endsWith(".obj")) return "OBJ";
        if (name.endsWith(".glb")) return "GLB";
        if (name.endsWith(".gltf")) return "glTF";
        return "Unknown";
    }

    public static HatMesh read(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("File is larger than 64 MB");
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".bbmodel")) return BlockbenchFormat.read(file);
        if (name.endsWith(".obj")) return ObjFormat.read(file);
        if (name.endsWith(".gltf") || name.endsWith(".glb")) return GltfFormat.read(file);
        throw new IOException("Choose a .bbmodel, .obj, .gltf or .glb file");
    }

    // ------------------------------------------------------------------ shared helpers

    /** PNG, JPEG, BMP or GIF bytes as pixels; null if the image cannot be read. */
    static Image decode(byte[] bytes) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() > MAX_IMAGE_SIDE || image.getHeight() > MAX_IMAGE_SIDE) return null;
            int w = image.getWidth(), h = image.getHeight();
            return new Image(image.getRGB(0, 0, w, h, null, 0, w), w, h);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The bytes of a base64 {@code data:} URI, or null when it is not one. */
    static byte[] dataUri(String uri) {
        if (uri == null || !uri.startsWith("data:")) return null;
        int comma = uri.indexOf(',');
        if (comma < 0 || !uri.substring(0, comma).endsWith(";base64")) return null;
        try {
            return Base64.getDecoder().decode(uri.substring(comma + 1).trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * A file the model refers to, resolved next to it. Absolute paths and paths leaving the model's folder are
     * refused, so a model can only read its own files. Null when missing or refused.
     */
    static Path sibling(Path model, String reference) {
        if (reference == null || reference.isBlank()) return null;
        String cleaned = java.net.URLDecoder.decode(reference.replace('\\', '/').replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
        if (cleaned.startsWith("/") || cleaned.contains(":")) {
            // Absolute paths from the author's computer: try the bare file name next to the model instead.
            cleaned = cleaned.substring(cleaned.lastIndexOf('/') + 1);
        }
        Path folder = model.toAbsolutePath().normalize().getParent();
        if (folder == null) return null;
        Path resolved = folder.resolve(cleaned).normalize();
        if (!resolved.startsWith(folder) || !Files.isRegularFile(resolved)) return null;
        return resolved;
    }

    /** Reads an image the model refers to by data URI or by a file next to it; null when unavailable. */
    static Image image(Path model, String reference) {
        byte[] inline = dataUri(reference);
        if (inline != null) return decode(inline);
        Path file = sibling(model, reference);
        if (file == null) return null;
        try {
            if (Files.size(file) > MAX_FILE_BYTES) return null;
            return decode(Files.readAllBytes(file));
        } catch (IOException e) {
            return null;
        }
    }

    static int argb(float r, float g, float b, float a) {
        return Math.round(Math.clamp(a, 0f, 1f) * 255f) << 24 | Math.round(Math.clamp(r, 0f, 1f) * 255f) << 16
            | Math.round(Math.clamp(g, 0f, 1f) * 255f) << 8 | Math.round(Math.clamp(b, 0f, 1f) * 255f);
    }
}
