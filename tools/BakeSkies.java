import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.metadata.IIOMetadataNode;

/**
 * Offline texture packer. Run from Felles-Visuals with JDK 25
 *   java tools/BakeSkies.java <SkiesReviewed>
 * Only the sky frustum is in the game. Project past the avatar cutout using a smooth continuation
 * of the sky at its edges. No artist files, metadata, lower canvas or absolute paths in the jar.
 */
public class BakeSkies {
    // At 68 degrees vertical, 2720 source pixels span a little over 100 degrees horizontally.
    // 816 rows allow the horizon to sit at 51% of the original 1530px composition with overscan.
    static final int W = 2720, H = 816;
    record Frame(String file, String id, double crown) {}
    static final List<Frame> FRAMES = List.of(
        new Frame("amber-solar-eclipse-cos", "eclipse_solar", .415),
        new Frame("crimson-eclipse-cos", "eclipse_crimson", .436),
        new Frame("violet-eclipse-nocos", "eclipse_violet", .443),
        // The violet-cyan version uses the same sky behind a different outfit.
        new Frame("cyan-violet-ringed-eclipse-cos", "eclipse_cyan", .443),
        new Frame("golden-black-hole-cos", "hole_golden", .441),
        new Frame("ember-ringed-planet-cos", "ring_ember", .443),
        new Frame("emerald-ringed-planet-cos", "ring_emerald", .443),
        new Frame("golden-ringed-planet-cos", "ring_golden", .443),
        new Frame("turquoise-ringed-planet-cos", "ring_turquoise", .443),
        new Frame("frost-aurora-planet-cos", "ring_frost", .443),
        new Frame("azure-cosmic-vortex-cos", "vortex_azure", .443),
        new Frame("golden-celestial-rift-cos", "vortex_gold", .390),
        new Frame("amethyst-nebula-rift-cos", "vortex_amethyst", .443),
        new Frame("prismatic-spiral-galaxy-nocos", "vortex_prismatic", .443),
        new Frame("violet-cosmic-vortex-nocos", "vortex_violet", .443),
        new Frame("inferno-vortex-nocos", "inferno", .443),
        new Frame("crimson-firestorm-nocos", "firestorm", .412),
        new Frame("turquoise-nebula-nocos", "nebula", .443)
    );

    static boolean occluded(Frame scene, int x, int y) {
        double u = (x + .5) / W, v = (y + .5) / 1530.0;
        double dx = Math.abs(u - .5);
        if (v >= scene.crown && dx < .028 + Math.max(0, v - .49) * 1.65) return true;
        if (v >= .491 && u > .442 && u < .585) return true;
        return switch (scene.id) {
            case "vortex_gold" -> v > .38 && dx < .053 || v > .462 && dx < .066;
            case "firestorm" -> v > .409 && dx < .069;
            case "eclipse_violet" -> v > .477 && dx < .061;
            case "eclipse_cyan", "vortex_prismatic" -> v > .472 && u > .50 && u < .571;
            default -> false;
        };
    }

    // Solve the small masked patch as a harmonic field on a grid. Fixed boundary samples are
    // exclusively sky. The bottom is already in fog, so a horizontal interpolation suffices there.
    static void bake(Frame scene, BufferedImage image) {
        int[] rgb = ((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        int left = 1050, n = 620, top = 560, size = n * (H - top);
        boolean[] mask = new boolean[size];
        for (int i = 0; i < size; i++) mask[i] = occluded(scene, left + i % n, top + i / n);
        for (int shift : new int[]{16, 8, 0}) {
            float[] field = new float[size];
            for (int i = 0; i < size; i++)
                field[i] = rgb[(top + i / n) * W + left + i % n] >> shift & 255;
            for (int row = 0; row < size; row += n) {
                for (int col = 1; col < n - 1; col++) {
                    if (!mask[row + col]) continue;
                    int a = col - 1;
                    while (mask[row + col]) col++;
                    for (int x = a + 1; x < col; x++)
                        field[row+x] = (field[row+a]*(col-x) + field[row+col]*(x-a))/(col-a);
                }
            }
            // Successive over-relaxation. Keep the high-frequency structure outside the mask untouched.
            for (int step = 0; step < 300; step++) {
                for (int i = n; i < size - n; i++) if (mask[i])
                    field[i] += 1.96f * ((field[i-1]+field[i+1]+field[i-n]+field[i+n]) * .25f - field[i]);
            }
            for (int i = 0; i < size; i++) if (mask[i]) {
                int k = (top + i / n) * W + left + i % n;
                rgb[k] = (rgb[k] & ~(255 << shift)) | Math.clamp(Math.round(field[i]), 0, 255) << shift;
            }
        }
    }

    static void write(BufferedImage sky, Path target) throws Exception {
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var stream = ImageIO.createImageOutputStream(Files.newOutputStream(target))) {
            writer.setOutput(stream);
            var param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(.965f);
            // 4:4:4 preserves the intense, thin coloured coronas.
            var type = javax.imageio.ImageTypeSpecifier.createFromRenderedImage(sky);
            var meta = writer.getDefaultImageMetadata(type, param);
            var name = meta.getNativeMetadataFormatName();
            var root = (IIOMetadataNode)meta.getAsTree(name);
            var comps = root.getElementsByTagName("componentSpec");
            for (int i = 0; i < comps.getLength(); i++) {
                var node = (IIOMetadataNode)comps.item(i);
                node.setAttribute("HsamplingFactor", "1");
                node.setAttribute("VsamplingFactor", "1");
            }
            meta.setFromTree(name, root);
            writer.write(null, new IIOImage(sky, null, meta), param);
        } finally { writer.dispose(); }
    }

    public static void main(String[] args) throws Exception {
        var output = Path.of("src/main/resources/assets/fellesvisuals/textures/sky/art");
        Files.createDirectories(output);
        for (var scene : FRAMES) {
            var raw = ImageIO.read(Path.of(args[0], scene.file + ".jpg").toFile());
            if (raw.getWidth() * 9 != raw.getHeight() * 16 || raw.getWidth() < W)
                throw new IllegalArgumentException("Unexpected canvas for " + scene.file);
            var sky = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            var g = sky.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(raw, 0, 0, W, 1530, null);
            g.dispose();
            bake(scene, sky);
            write(sky, output.resolve(scene.id + ".jpg"));
        }
    }
}
