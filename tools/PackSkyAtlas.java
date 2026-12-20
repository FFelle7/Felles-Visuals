import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Offline GPU atlas packer. Run from the module root, using the shipped sky materials. */
public class PackSkyAtlas {
    public static void main(String[] args) throws Exception {
        Path assets = Path.of("src/main/resources/assets/fellesvisuals/textures");
        String[] scenes = { "ring_emerald", "vortex_azure", "eclipse_cyan", "hole_golden", "ring_frost", "inferno",
            "firestorm", "vortex_prismatic", "eclipse_solar", "nebula", "vortex_violet", "vortex_amethyst",
            "vortex_gold", "ring_ember", "ring_turquoise", "ring_golden", "eclipse_crimson", "eclipse_violet" };
        int w = 352, h = 264;
        BufferedImage atlas = new BufferedImage(6*w, 3*h, BufferedImage.TYPE_INT_RGB);
        var g = atlas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        for (int i=0; i<scenes.length; i++) {
            BufferedImage image = ImageIO.read(assets.resolve("sky/art/"+scenes[i]+".jpg").toFile());
            int x = (i%6)*w, y = (i/6)*h;
            g.drawImage(image, x,y,x+w,y+h, 816,0,1904,816,null);
        }
        g.dispose();
        var output = assets.resolve("cosmetics/sky_collection.png").toFile();
        output.getParentFile().mkdirs();
        ImageIO.write(atlas, "png", output);
    }
}
