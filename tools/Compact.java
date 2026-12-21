import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Optional smaller distribution. Never overwrite the original archive. */
class Compact {
    static final String BASE = "assets/fellesvisuals/textures/";
    static final Set<String> ATLAS = Set.of("gui/ground_gallery.png", "gui/weather_gallery.png",
            "gui/motion_gallery.png", "cosmetics/sky_collection.png", "cosmetics/selected_sets.png",
            "cosmetics/relics.png");
    static byte[] preview(String name, byte[] original) throws IOException {
        if (!name.startsWith(BASE)) return original;
        String path = name.substring(BASE.length());
        boolean sky = path.startsWith("sky/art/") && path.endsWith(".jpg");
        if (!sky && !ATLAS.contains(path)) return original;
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(original));
        if (src == null) throw new IOException("Cannot decode " + path);
        int w = src.getWidth(), h = src.getHeight();
        if (sky && w <= 800) return original;
        if (!sky && ((w | h) & 1) != 0) throw new IOException("Unexpected atlas size " + path);
        int width = sky ? 800 : w / 2;
        int height = sky ? (int)Math.round(h * 800.0 / w) : h / 2;
        var dst = new BufferedImage(width, height, sky ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, width, height, null);
        } finally { g.dispose(); }
        var bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(dst, sky ? "jpg" : "png", bytes)) throw new IOException("Missing image writer");
        return bytes.size() < original.length ? bytes.toByteArray() : original;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("Expected input.jar output.jar [discord-cape.gif]");
        Path input = Path.of(args[0]), output = Path.of(args[1]).toAbsolutePath();
        if (Files.exists(output) && Files.isSameFile(input, output)) throw new IOException("Use a separate output");
        byte[] cape = args.length == 3 ? Files.readAllBytes(Path.of(args[2])) : null;
        if (cape != null && !java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(cape)).equals("ef2b19129adf62c1a7a9f1aa3bc28fffd912ebd6647cc58368d3122b1e945c0d"))
            throw new IOException("Unexpected Discord cape variant");
        Path tmp = Files.createTempFile(output.getParent(), "compact", ".tmp");
        int changed = 0;
        try (ZipFile source = new ZipFile(input.toFile())) {
            try (var zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                for (ZipEntry e : Collections.list(source.entries())) {
                    String name = e.getName();
                    if (name.matches("(?i)META-INF/[^/]+[.](SF|RSA|DSA|EC)")) throw new IOException("Use unsigned input");
                    var entry = new ZipEntry(name);
                    entry.setTimeLocal(java.time.LocalDateTime.of(2000,1,1,0,0));
                    zip.putNextEntry(entry);
                    try (InputStream stream = source.getInputStream(e)) {
                        byte[] data = stream.readAllBytes(), packed = preview(name, data);
                        if (cape != null && name.equals("assets/fellesvisuals/capes/Glowberry Vine.gif")) packed = cape;
                        if (packed != data) changed++;
                        zip.write(packed);
                    }
                    zip.closeEntry();
                }
            }
            try (ZipFile check = new ZipFile(tmp.toFile())) {
                if (source.size() != check.size()) throw new IOException("Entry count changed");
                for (ZipEntry e : Collections.list(source.entries())) {
                    var copy = check.getEntry(e.getName());
                    if (copy == null) throw new IOException("Missing " + e.getName());
                    if (copy.getCrc() != e.getCrc()) {
                        try (var stream = check.getInputStream(copy)) {
                            if (ImageIO.read(stream) == null) throw new IOException("Invalid preview");
                        }
                    }
                }
            }
            System.out.printf("%d reduced images, %d bytes%n", changed, Files.size(tmp));
            Files.move(tmp, output, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
}
