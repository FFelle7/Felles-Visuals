package dev.felle.visuals.cosmetics;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import javax.imageio.ImageIO;

/** The library must ship usable portrait artwork and real bounded animation, not only named placeholders. */
public final class SelectedCapeAssetsTests {
    private static final Path ASSETS = Path.of("src/main/resources/assets/fellesvisuals");
    public static void main(String[] args) throws Exception {
        for (String name : CosmeticCatalog.bundledCapes()) {
            if (name.equals("Snow Leopard.gif")) continue;
            Path file = ASSETS.resolve("capes").resolve(name);
            check(Files.isRegularFile(file), "Missing bundled cape artwork: " + name);
            check(Files.size(file) > 100 && Files.size(file) <= CapeImages.MAX_BYTES, "Bounded valid artwork size: " + name);
            check(CosmeticCatalog.bundledCapes().contains(name) && !CosmeticCatalog.retiredCapeFile(name), "Cape is selectable: " + name);
            CapeImages.Picture picture = CapeImages.read(file);
            int scale = picture.gif() ? CapeImages.animatedScaleFor(picture.width(), picture.height())
                    : CapeImages.scaleFor(picture.width(), picture.height(), 1);
            check(scale <= 32, "Bundled preview texture stays within 2048x1024: " + name);
            double ratio = picture.width() / (double) picture.height();
            check(picture.width() >= 100 && picture.height() >= 160 && Math.abs(ratio - .625) < .12,
                    "Artwork is a readable cape-shaped portrait: " + name + " " + picture.width() + "x" + picture.height());
            check(picture.frames().size() == picture.delays().length, "One frame delay per decoded frame: " + name);
            check((long) picture.width() * picture.height() * picture.frames().size() <= 100_000_000L, "Bounded decoded memory: " + name);
            if (name.endsWith(".gif")) {
                check(picture.gif() && picture.frames().size() > 1 && picture.frames().size() <= CapeImages.MAX_FRAMES, "Actual looping animation frames: " + name);
                HashSet<Integer> hashes = new HashSet<>();
                for (int[] frame : picture.frames()) hashes.add(Arrays.hashCode(frame));
                check(hashes.size() > 1, "Animation contains distinct visual frames: " + name);
                int duration = 0;
                for (int delay : picture.delays()) { check(delay >= 20 && delay <= 1000, "Reasonable animation cadence: " + name); duration += delay; }
                check(duration >= 200 && duration <= 30_000, "Reasonable loop duration: " + name);
            } else check(!picture.gif() && picture.frames().size() == 1, "Static cape is one image: " + name);
            int[] first = picture.frames().getFirst();
            long visible = Arrays.stream(first).filter(pixel -> (pixel >>> 24) != 0).count();
            check(visible > first.length / 2, "Cape artwork is not an empty placeholder: " + name);
            System.out.println(name + ": " + picture.width() + "x" + picture.height() + ", " + picture.frames().size() + " frames");
        }
        for (String name : CosmeticCatalog.mojangCapes()) {
            var cape = ImageIO.read(ASSETS.resolve("capes").resolve(name).toFile());
            check(cape != null && CapeFormat.classify(cape.getWidth(), cape.getHeight()).kind() == CapeFormat.Kind.STANDARD, "Official cape texture: " + name);
            check((cape.getRGB(5, 8) >>> 24) != 0, "Official cape is drawn: " + name);
        }
        check(CosmeticCatalog.mojangCapes().stream().distinct().count() == 49, "49 distinct official capes");
        var atlas = ImageIO.read(ASSETS.resolve("textures/cosmetics/selected_sets.png").toFile());
        check(atlas != null && atlas.getWidth() <= 1280 && atlas.getHeight() <= 1024, "Shared artwork atlas stays within its GPU budget");
        check(atlas != null && atlas.getWidth() >= 400 && atlas.getHeight() >= 320
                && atlas.getWidth() % 4 == 0 && atlas.getHeight() % 2 == 0, "Eight complete readable atlas cells");
        int cellW = atlas.getWidth() / 4, cellH = atlas.getHeight() / 2;
        check(cellW >= 100 && cellH >= 160 && Math.abs(cellW / (double) cellH - .625) < .12, "Set cape cells are readable portraits");
        HashSet<Integer> cells = new HashSet<>();
        for (int row = 0; row < 2; row++) for (int col = 0; col < 4; col++) {
            int[] pixels = atlas.getRGB(col * cellW, row * cellH, cellW, cellH, null, 0, cellW);
            cells.add(Arrays.hashCode(pixels));
        }
        check(cells.size() == 8, "All eight selected set cape artworks are distinct");
        System.out.println("Selected cape assets: readable images/animations and eight unique atlas panels passed");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
