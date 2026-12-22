package dev.felle.visuals.lighting;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.imageio.ImageIO;

/** The derived layers match the hand-made ones they replaced, pixel by pixel, with Minecraft's own textures. */
public final class SculkGlowTests {
    private static final Map<String, String> EXPECTED = Map.ofEntries(
            Map.entry("calibrated_sculk_sensor_input_side", "16x16 e8ac1b44b5cd6ae1"),
            Map.entry("calibrated_sculk_sensor_top", "16x16 108cfeec8ad68076"),
            Map.entry("sculk", "16x64 239015734bbac83c"),
            Map.entry("sculk_catalyst_bottom", "16x16 0e770cfebc72ac34"),
            Map.entry("sculk_catalyst_side", "16x16 c561d73141b17821"),
            Map.entry("sculk_catalyst_side_bloom", "16x128 a0955899aecd2fb9"),
            Map.entry("sculk_catalyst_top", "16x16 6bdd2afce09e9def"),
            Map.entry("sculk_catalyst_top_bloom", "16x128 ea183a7cea075430"),
            Map.entry("sculk_sensor_bottom", "16x16 925635b44fd9bd14"),
            Map.entry("sculk_sensor_side", "16x16 fbca7b75d54d4eea"),
            Map.entry("sculk_sensor_tendril_active", "16x256 cf9ecab0c45f630c"),
            Map.entry("sculk_sensor_tendril_inactive", "16x256 f13b1ef1cd72fa79"),
            Map.entry("sculk_sensor_top", "16x16 8912290df210cc17"),
            Map.entry("sculk_shrieker_bottom", "16x16 925635b44fd9bd14"),
            Map.entry("sculk_shrieker_can_summon_inner_top", "16x160 2a78b745cd9ab70e"),
            Map.entry("sculk_shrieker_inner_top", "16x160 988393101da63bea"),
            Map.entry("sculk_shrieker_side", "16x16 3ddfc34c983e96d0"),
            Map.entry("sculk_vein", "16x64 b898fed09a95db0e"));

    public static void main(String[] args) throws Exception {
        check(EXPECTED.keySet().equals(java.util.Set.copyOf(SculkGlow.TEXTURES)), "Every glowing texture is covered");
        for (String name : SculkGlow.TEXTURES) {
            try (var in = SculkGlow.class.getResourceAsStream("/assets/minecraft/textures/block/" + name + ".png")) {
                check(in != null, "Minecraft has " + name);
                var image = ImageIO.read(in);
                var hash = MessageDigest.getInstance("SHA-256");
                for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                    int c = SculkGlow.glow(image.getRGB(x, y));
                    hash.update(new byte[] {(byte) (c >>> 24), (byte) (c >> 16), (byte) (c >> 8), (byte) c});
                }
                String found = image.getWidth() + "x" + image.getHeight() + " " + HexFormat.of().formatHex(hash.digest(), 0, 8);
                check(found.equals(EXPECTED.get(name)), name + ": " + found);
            }
        }
        for (int c : new int[] {0, 0xFF000000, 0xFFFFFFFF, 0xFF808080, 0xFFFF0000, 0xFF111B21, 0xFF546498, 0x0029DFEB})
            check(SculkGlow.glow(c) == 0, "Stays dark: " + Integer.toHexString(c));
        check(SculkGlow.glow(0xFF29DFEB) == 0xFF2DF9FF, "Bright specks are lifted without overflow");
        check(SculkGlow.glow(0x8029DFEB) >>> 24 == 0x80, "A pack's own transparency is kept");
        Path resources = Path.of("src/main/resources/assets");
        check(!Files.exists(resources.resolve("fellesvisuals/textures/block/glow")), "No sculk picture is bundled");
        try (var models = Files.list(resources.resolve("minecraft/models/block"))) {
            for (Path model : models.toList()) {
                var used = java.util.regex.Pattern.compile("fellesvisuals:block/glow/([a-z_]+)").matcher(Files.readString(model));
                while (used.find()) check(SculkGlow.TEXTURES.contains(used.group(1)), model.getFileName() + " uses " + used.group(1));
            }
        }
        System.out.println("SculkGlow: 18 derived layers identical to the previous artwork");
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
