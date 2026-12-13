package dev.felle.visuals.cosmetics;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Style ids shared with the shaders, emitted light colours, and wing / ribbon geometry that renders cleanly. */
public final class CosmeticsTest {
    private static final Path SHADERS = Path.of("src/main/resources/assets/fellesvisuals/shaders/core");

    public static void main(String[] args) throws Exception {
        shaderIdsMatch();
        selectedSets();
        lightColours();
        wingGeometry();
        tails();
        lightning();
        System.out.println("Cosmetics: shader ids, glow colours, wing fans, tails and lightning are consistent");
    }

    private static void shaderIdsMatch() throws Exception {
        Map<String, Integer> surface = defines(SHADERS.resolve("cosmetic_surface.fsh"));
        Map<String, CosmeticStyle> styles = Map.ofEntries(Map.entry("S_SOLID", CosmeticStyle.SOLID), Map.entry("S_FIRE", CosmeticStyle.FIRE), Map.entry("S_GALAXY", CosmeticStyle.GALAXY),
            Map.entry("S_STORM", CosmeticStyle.STORM), Map.entry("S_GOLD", CosmeticStyle.DIVINE_GOLD), Map.entry("S_ECLIPSE", CosmeticStyle.ECLIPSE), Map.entry("S_PRISMATIC", CosmeticStyle.PRISMATIC),
            Map.entry("S_DIAMOND", CosmeticStyle.CELESTIAL_DIAMOND), Map.entry("S_SILVER", CosmeticStyle.SPECTRAL_SILVER), Map.entry("S_BLOODMOON", CosmeticStyle.BLOODMOON), Map.entry("S_DARKNESS", CosmeticStyle.DARKNESS),
            Map.entry("S_AURORA", CosmeticStyle.AURORA), Map.entry("S_SAKURA", CosmeticStyle.SAKURA), Map.entry("S_NEON", CosmeticStyle.NEON));
        styles.forEach((define, style) -> check(surface.get(define) == style.id, define + " != " + style));
        check(surface.get("P_MEMBRANE") == SurfaceWriter.MEMBRANE && surface.get("P_BONE") == SurfaceWriter.BONE && surface.get("P_BAND") == SurfaceWriter.BAND
            && surface.get("P_TAIL") == SurfaceWriter.TAIL && surface.get("P_GEM") == SurfaceWriter.GEM && surface.get("P_HAT") == SurfaceWriter.HAT,
            "surface part ids drifted");
        check(surface.get("H_GOLD") == BuiltInHats.GOLD && surface.get("H_GEM") == BuiltInHats.GEM && surface.get("H_VELVET") == BuiltInHats.VELVET
            && surface.get("H_PEARL") == BuiltInHats.PEARL && surface.get("H_STRAW") == BuiltInHats.STRAW && surface.get("H_RIBBON") == BuiltInHats.RIBBON
            && surface.get("H_HALO") == BuiltInHats.HALO && surface.get("H_SILVER") == BuiltInHats.SILVER
            && surface.get("H_BRIGHT_GOLD") == BuiltInHats.BRIGHT_GOLD, "hat material ids drifted");
        Map<String, Integer> fx = defines(SHADERS.resolve("cosmetic_fx.fsh"));
        check(fx.get("SH_GLOW") == FxWriter.GLOW && fx.get("SH_STAR") == FxWriter.STAR && fx.get("SH_CRESCENT") == FxWriter.CRESCENT
            && fx.get("SH_FLAME") == FxWriter.FLAME && fx.get("SH_BOLT") == FxWriter.BOLT && fx.get("SH_LINE") == FxWriter.LINE
            && fx.get("SH_EMBER") == FxWriter.EMBER && fx.get("SH_EDGE") == FxWriter.EDGE && fx.get("SH_SPIRAL") == FxWriter.SPIRAL
            && fx.get("SH_PETAL") == FxWriter.PETAL && fx.get("SH_CURTAIN") == FxWriter.CURTAIN && fx.get("SH_PIXEL") == FxWriter.PIXEL
            && fx.get("SH_DROP") == FxWriter.DROP && fx.get("SH_SMOKE") == FxWriter.SMOKE && fx.get("SH_CINDER") == FxWriter.CINDER
            && fx.get("SH_BUBBLE") == FxWriter.BUBBLE && fx.get("SH_SHARD") == FxWriter.SHARD, "fx shape ids drifted");
        // Settings and the hub page store these names; they must keep resolving.
        for (String name : List.of("SOLID", "FIRE", "GALAXY", "STORM", "DIVINE_GOLD", "ECLIPSE", "PRISMATIC", "CELESTIAL_DIAMOND", "SPECTRAL_SILVER", "BLOODMOON", "DARKNESS", "AURORA", "SAKURA", "NEON")) check(CosmeticStyle.of(name).name().equals(name), name);
        check(CosmeticStyle.of(null) == CosmeticStyle.SOLID && CosmeticStyle.of("BOGUS") == CosmeticStyle.SOLID, "unknown styles fall back to solid");
        var retired = new dev.felle.visuals.SkySettings();
        retired.wingsEnabled = retired.bandanaEnabled = retired.capeEnabled = true;
        retired.wingsPattern = retired.bandanaPattern = retired.capeTheme = retired.capeThemeChoice = "SAKURA";
        retired.normalize();
        check(!retired.wingsEnabled && !retired.bandanaEnabled && !retired.capeEnabled
            && !CosmeticCatalog.selectableWing("SAKURA") && !CosmeticCatalog.selectableHeadband("SAKURA")
            && !CosmeticStyle.SAKURA.hasThemedCape(), "retired Sakura cannot be worn or offered");
        for (String name : List.of("CELESTIAL_DIAMOND", "SPECTRAL_SILVER", "BLOODMOON", "DARKNESS")) {
            var settings = new dev.felle.visuals.SkySettings();
            settings.wingsPattern = name; settings.bandanaPattern = name; settings.capeTheme = name; settings.capeThemeChoice = name;
            settings.normalize();
            check(name.equals(settings.wingsPattern) && name.equals(settings.bandanaPattern)
                && name.equals(settings.capeTheme) && name.equals(settings.capeThemeChoice), "new set persists: " + name);
        }
    }

    private static void lightColours() {
        // Colourless picks give white light: dark grey still burns brightly, black storm and galaxy are white on black.
        check(CosmeticStyle.FIRE.glow(0x222222) == 0xFFFFFF, "dark fire should glow white");
        check(CosmeticStyle.GALAXY.glow(0x000000) == 0xFFFFFF, "black galaxy is colourless");
        check(CosmeticStyle.STORM.glow(0xFFFFFF) == 0xFFFFFF, "white storm is colourless");
        int blue = CosmeticStyle.STORM.glow(0x102040);
        check((blue & 255) == 255 && ((blue >> 8) & 255) == 128 && ((blue >> 16) & 255) == 64, "hue is kept at full brightness: " + Integer.toHexString(blue));
        check(CosmeticStyle.DIVINE_GOLD.surfaceTint(0x123456) == CosmeticStyle.DIVINE_GOLD.surfaceTint(0xFF00FF), "fixed styles ignore the colour");
        check(CosmeticStyle.SOLID.surfaceTint(0x123456) == 0x123456, "solid uses the chosen colour as is");
    }

    private static void selectedSets() throws Exception {
        String[] names = {"ROSE_QUARTZ", "TIDEPOOL", "THE_ABYSS", "THORNROSE", "BLEEDING_HEART", "GHOST_ORCHID", "EMBER_PETAL", "NIGHTSHADE"};
        Map<String, Integer> surface = defines(SHADERS.resolve("cosmetic_surface.fsh"));
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            check(CosmeticStyle.exists(name), "Missing selected set: " + name);
            CosmeticStyle style = CosmeticStyle.of(name);
            check(style.id == 15 + i && surface.get("S_" + name) == style.id, "Selected set id/atlas order drifted: " + name);
            check(style.onBody() && !style.recolorable, "Selected set must dress wings, bandana and cape with fixed palette: " + name);
            check(WingSkeleton.Shape.of(style) == WingSkeleton.Shape.BAT, "Reference bat silhouette changed: " + name);
            var settings = new dev.felle.visuals.SkySettings();
            settings.wingsPattern = name; settings.bandanaPattern = name; settings.capeTheme = name; settings.capeThemeChoice = name;
            settings.wingsEnabled = settings.bandanaEnabled = settings.capeEnabled = true;
            settings.normalize();
            boolean wings = CosmeticCatalog.selectableWing(name), bandana = CosmeticCatalog.selectableHeadband(name);
            check(settings.wingsEnabled == wings && settings.wingsPattern.equals(wings ? name : "SOLID"), "Wing migration: " + name);
            check(settings.bandanaEnabled == bandana && settings.bandanaPattern.equals(bandana ? name : "SOLID"), "Bandana migration: " + name);
            check(settings.capeEnabled == style.hasThemedCape() && settings.capeTheme.equals(style.hasThemedCape() ? name : ""), "Cape migration: " + name);
        }
        String shader = Files.readString(SHADERS.resolve("cosmetic_surface.fsh"));
        check(shader.contains("selectedCape") && shader.contains("textureSize(Sampler0"), "Selected capes need atlas artwork with edge-safe texel sampling");
    }

    private static void wingGeometry() {
        for (var shape : WingSkeleton.Shape.values()) {
            for (int frame = 0; frame < 120; frame++) {
                WingSkeleton pose = WingSkeleton.at(frame / 60.0, shape);
                for (int panel = 0; panel < 3; panel++) {
                    float[] previous = null;
                    for (float[] point : pose.panel(panel, 16)) {
                        float[] ray = Vec.sub(point, pose.point(WingSkeleton.HUB));
                        if (previous != null) check(Vec.dot(Vec.cross(previous, ray), pose.planeNormal) > 0,
                                "inverted membrane on " + shape + " frame " + frame);
                        previous = ray;
                    }
                }
            }
        }
        float[] low = WingSkeleton.at(.16).point(WingSkeleton.TIP);
        float[] high = WingSkeleton.at(1.16).point(WingSkeleton.TIP);
        check(low[0] > .93f && high[0] < .55f && low[1] - high[1] > .9f, "spread to high V");
        check(Vec.length(Vec.sub(low, WingSkeleton.at(2.16).point(WingSkeleton.TIP))) < 1e-5f, "two-second beat");
        for (int frame = 0; frame < 240; frame++) {
            double seconds = frame / 30.0;
            WingSkeleton wing = WingSkeleton.at(seconds);
            check(wing.planeNormal[2] > 0.6f, "wing faces away from the back");
            for (float[] p : wing.p) check(Math.abs(p[0]) < 1.3f && p[1] > -0.80f && p[1] < 0.62f && Math.abs(p[2]) < 0.85f, "wing point out of bounds (the beat sweeps the tips well back)");
            // Each panel is a fan around the hub: the outline must sweep in one direction without folding.
            for (int panel = 0; panel < 3; panel++) {
                List<float[]> edge = wing.panel(panel, 10);
                float[] hub = wing.point(WingSkeleton.HUB);
                double previous = Double.NaN;
                for (float[] q : edge) {
                    double angle = Math.atan2(q[1] - hub[1], q[0] - hub[0]);
                    check(Double.isNaN(previous) || angle > previous, "panel " + panel + " folds at frame " + frame);
                    previous = angle;
                }
            }
            WingSkeleton next = WingSkeleton.at(seconds + 1 / 60.0);
            WingSkeleton before = WingSkeleton.at(seconds - 1 / 60.0);
            float[] step = Vec.sub(next.point(WingSkeleton.TIP), wing.point(WingSkeleton.TIP));
            float[] prior = Vec.sub(wing.point(WingSkeleton.TIP), before.point(WingSkeleton.TIP));
            check(Vec.length(step) < .034f && Vec.length(Vec.sub(step, prior)) < .0025f, "continuous tip speed and reversal");
        }
        WingSkeleton rest = WingSkeleton.rest();
        // Scallops curve inward toward the hub, between the finger tips.
        for (int i = 0; i < 3; i++) {
            float[] chord = Vec.lerp(rest.scallop(i, 0f), rest.scallop(i, 1f), 0.5f);
            check(rest.scallop(i, 0.5f)[1] < chord[1], "scallop " + i + " should arc upward");
        }
        check(rest.boneDistance(rest.point(WingSkeleton.F2)) < 1e-6f, "finger tips lie on bones");
        check(rest.point(WingSkeleton.TIP)[0] > 1.0f && rest.point(WingSkeleton.WRIST)[1] < 0f, "drooping span with a raised wrist");
        float[] tracked = rest.place(0.56f, 0.135f, 0f);
        check(Vec.length(Vec.sub(tracked, Vec.of(0.56f, 0.135f, 0f))) < 1e-6f, "rest placement is identity");
    }

    private static void tails() {
        for (CosmeticStyle style : CosmeticStyle.values()) {
            for (int frame = 0; frame < 120; frame++) {
                float t = frame / 24f;
                for (int r = 0; r < 2; r++) {
                    for (int k = 0; k <= 10; k++) {
                        float[] c = BandanaRenderer.tailPoint(style, r, k / 10f, t);
                        // Hanging just behind the head, never sticking out to the side or below the chin.
                        check(c[2] > BandanaRenderer.OUTER && c[2] < BandanaRenderer.OUTER + 0.04f, "tail leaves the back of the head: " + style + " u=" + k + " z-OUTER=" + (c[2] - BandanaRenderer.OUTER));
                        check(Math.abs(c[0]) < 0.08f && c[1] < 0f, "tail sticks out of the head's outline");
                    }
                }
            }
        }
    }

    private static void lightning() {
        float[][] bolt = Lightning.channel(0f, 0f, 1f, 0f, 4, 0.5f, 42);
        check(bolt.length == 17, "2^depth segments");
        check(bolt[0][0] == 0f && bolt[16][0] == 1f && bolt[16][1] == 0f, "a channel keeps its endpoints");
        float[][] again = Lightning.channel(0f, 0f, 1f, 0f, 4, 0.5f, 42);
        boolean jagged = false;
        for (int i = 0; i < bolt.length; i++) {
            check(bolt[i][0] == again[i][0] && bolt[i][1] == again[i][1], "a bolt keeps its shape for its lifetime");
            check(Math.abs(bolt[i][1]) < 0.4f, "a bolt stays near its line");
            jagged |= Math.abs(bolt[i][1]) > 0.01f;
        }
        check(jagged, "lightning should be jagged");
    }

    private static Map<String, Integer> defines(Path shader) throws Exception {
        var matcher = Pattern.compile("(?m)^#define (\\w+) (\\d+)$").matcher(Files.readString(shader));
        var map = new java.util.HashMap<String, Integer>();
        while (matcher.find()) map.put(matcher.group(1), Integer.parseInt(matcher.group(2)));
        return map;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
