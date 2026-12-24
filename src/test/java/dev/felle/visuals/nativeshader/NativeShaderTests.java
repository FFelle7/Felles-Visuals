package dev.felle.visuals.nativeshader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.felle.visuals.lighting.ShadowQuality;
import dev.felle.visuals.nativeshader.NativeShaderProfile.Preset;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** FClient Shaders without a game or GPU: colour over the day, falloff, tone curve, settings and the Iris guard. */
public final class NativeShaderTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        daylight();
        shade();
        lamps();
        falloff();
        tone();
        presets();
        settings();
        iris();
        frame();
        shaderText();
        ultra();
        absorption();
        film();
        water();
        sway();
        shadowSwitch();
        allocation();
        System.out.println("Native shader tests passed (" + checks + " checks)");
    }

    private static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    private static void near(float a, float b, float room, String what) { check(Math.abs(a - b) <= room, what + ": " + a + " and " + b); }
    private static float luma(float[] c) { return NativeShaderMath.luma(c[0], c[1], c[2]); }

    private static LightingCurve at(double height, double morning, double rain) {
        var curve = new LightingCurve();
        curve.update((float) height, (float) morning, (float) rain, 1f, 1f);
        return curve;
    }

    private static void daylight() {
        var noon = at(1, 0, 0); var dawn = at(0.08, 1, 0); var dusk = at(0.08, -1, 0); var night = at(-1, 0, 0);
        check(noon.key[0] > noon.key[2] && noon.key[0] / noon.key[2] < 1.25f, "noon is only slightly warm");
        check(dusk.key[0] / dusk.key[2] > 1.7f, "sunset is golden");
        check(dawn.key[0] / dawn.key[2] > 1.3f && dawn.key[2] > dusk.key[2], "dawn is warm and pinker than dusk");
        check(night.key[2] / night.key[0] > 1.4f, "moonlight is blue");
        check(noon.day == 1 && night.day == 0 && dusk.golden > 0.8f && noon.golden == 0 && night.golden == 0, "phases");
        // A whole day in steps of a quarter tick of the sun: no jumps, no brightness change, nothing invalid.
        float[] last = null;
        for (int i = 0; i <= 96000; i++) {
            double angle = i / 96000.0 * Math.PI * 2;
            var c = at(Math.cos(angle), -Math.sin(angle), 0);
            near(luma(c.key), 1, 1e-4f, "key keeps its brightness");
            near(luma(c.fill), 1, 1e-4f, "fill keeps its brightness");
            for (float v : c.key) check(Float.isFinite(v) && v > 0.4f && v < 1.7f, "key in range " + v);
            float[] now = {c.key[0], c.key[1], c.key[2], c.shadow[0], c.shadow[1], c.shadow[2]};
            if (last != null) for (int j = 0; j < 6; j++) near(now[j], last[j], 0.002f, "no visible step at " + i);
            last = now;
        }
        var wet = at(0.08, -1, 1);
        check(wet.key[0] / wet.key[2] < dusk.key[0] / dusk.key[2] * 0.75f, "rain greys the sunset");
        var off = new LightingCurve();
        off.update(0.08f, -1, 0, 0, 0);
        for (int i = 0; i < 3; i++) { near(off.key[i], 1, 1e-6f, "no warmth, no tint"); near(off.shadow[i], 1, 1e-5f, "no cool shade, plain shadows"); }
    }

    private static void shade() {
        for (int step = -100; step <= 100; step++) for (int side = -1; side <= 1; side++) for (float rain : new float[] {0, 0.5f, 1}) {
            var c = at(step / 100.0, side, rain);
            float[] shaded = new float[3];
            for (int i = 0; i < 3; i++) {
                check(c.shadow[i] >= 0 && LightingCurve.SHADOW_CONTRAST * c.shadow[i] <= 1.00001f, "a shadow never removes more light than there is");
                shaded[i] = c.key[i] * (1 - LightingCurve.SHADOW_CONTRAST * c.shadow[i]);
            }
            near(luma(shaded), 1 - LightingCurve.SHADOW_CONTRAST, 0.02f, "shade is as dark as before at " + step);
            check(shaded[2] / shaded[0] >= c.key[2] / c.key[0] - 1e-4f, "shade is cooler than the light beside it");
            if (rain == 0) check(shaded[2] > shaded[0] * 1.05f, "clear-sky shade is blue, not grey");
        }
    }

    private static void lamps() {
        float[] c = new float[3];
        LightingCurve.warmLamps(1, c);
        check(c[0] > c[1] && c[1] > c[2] && c[0] / c[2] > 1.4f && c[0] / c[2] < 1.6f, "lamps turn amber");
        near(luma(c), 1, 1e-4f, "amber light is as bright as before");
        check(CoolLights.cool(0x6CCBFF) && CoolLights.cool(0x5FE0D6) && CoolLights.cool(0xC394FF), "soul fire, sculk and amethyst are cool");
        check(!CoolLights.cool(0xFFB977) && !CoolLights.cool(0xFF8A40) && !CoolLights.cool(0xFFDDA0) && !CoolLights.cool(0xF4EEFF), "torch, lava, glowstone and end rod are not");
    }

    private static void falloff() {
        near(NativeShaderMath.falloff(0, 12), 1, 0, "full at the source");
        near(NativeShaderMath.falloff(12, 12), 0, 0, "zero at the reach");
        near(NativeShaderMath.falloff(1e9f, 12), 0, 0, "zero beyond");
        check(Float.isFinite(NativeShaderMath.falloff(1, 0)), "no reach, no division by zero");
        float last = 2;
        for (int i = 0; i <= 1200; i++) {
            float v = NativeShaderMath.falloff(i / 100f, 12);
            check(v <= last && v >= 0, "always falling");
            if (i > 0) check(last - v < 0.004f || i == 1, "smooth");
            last = v;
        }
        check(NativeShaderMath.falloff(11.9f, 12) < 0.0002f, "no visible edge");
        // The strongest held light: a surface may brighten, but never past what the curve allows.
        for (float light = 0; light <= 1; light += 0.001f) {
            float lit = light + light * 2.4f * (1 - Math.clamp(light * 1.8f, 0, 1));
            check(lit <= 1.01f && lit >= light, "held light does not clip " + light);
        }
    }

    private static void tone() {
        for (float knee : new float[] {0.3f, 0.6f, 0.9f}) for (float white : new float[] {0.5f, 1, 1.4f, 2.5f}) {
            float last = -1;
            for (int i = 0; i <= 8000; i++) {
                float x = i / 1000f, y = NativeShaderMath.tone(x, knee, white);
                check(Float.isFinite(y) && y >= last - 1e-6f, "monotonic");
                check(y <= 1.000001f, "never above white: " + y);
                if (x <= knee) check(y == x, "mid tones untouched");
                if (x >= Math.max(white, 1) + 0.001f) near(y, 1, 1e-5f, "white is white");
                last = y;
            }
            near((NativeShaderMath.tone(knee + 0.001f, knee, white) - knee) / 0.001f, 1, 0.02f, "no crease at the knee");
        }
        float[] c = new float[3];
        for (int r = 0; r <= 20; r++) for (int g = 0; g <= 20; g++) for (int b = 0; b <= 20; b++) {
            c[0] = r / 8f; c[1] = g / 8f; c[2] = b / 8f;
            float r0 = c[0], g0 = c[1], b0 = c[2];
            NativeShaderMath.toneColor(c, 0.6f, 1.35f);
            for (float v : c) check(v >= 0 && v <= 1.00001f, "in range");
            check((r0 >= g0) == (c[0] >= c[1] - 1e-6f) || Math.abs(c[0] - c[1]) < 1e-6f, "hue order kept");
            check((g0 >= b0) == (c[1] >= c[2] - 1e-6f) || Math.abs(c[1] - c[2]) < 1e-6f, "hue order kept");
        }
    }

    private static void presets() {
        var p = new NativeShaderProfile();
        check(!p.enabled() && p.preset == Preset.OFF, "off by default");
        p.choose(Preset.LITE);
        check(p.enabled() && !p.post() && !p.shadows && p.lighting && p.water, "Lite has no extra passes");
        p.choose(Preset.BALANCED);
        check(p.post() && p.shadows && !p.sunRays && !p.fineContact && p.shadowQuality == ShadowQuality.BALANCED, "Balanced");
        p.choose(Preset.RICH);
        check(p.sunRays && p.fineContact && p.shadowQuality == ShadowQuality.HIGH && !p.adjusted(), "Rich");
        p.atmosphere = p.lighting = false;
        check(!p.rays() && !p.leaves(), "a switched-off group leaves nothing running");
        p.atmosphere = p.lighting = true;
        check(p.rays() && p.leaves() && !p.adjusted(), "and comes back");
        p.haze = 0.9f;
        check(p.adjusted(), "an adjustment is noticed");
        p.enable(false);
        check(!p.enabled(), "switched off");
        p.enable(true);
        check(p.preset == Preset.RICH && p.haze == 0.9f, "the switch keeps adjustments");
        p.choose(Preset.OFF); p.enable(true);
        check(p.preset == Preset.RICH && p.haze == 0.9f, "so does choosing Off");
        p.choose(Preset.RICH);
        check(!p.adjusted(), "choosing a preset resets it");
        p.choose(null);
        check(!p.enabled(), "null is Off");
    }

    private static void settings() {
        Gson json = new GsonBuilder().setPrettyPrinting().create();
        for (var preset : Preset.values()) {
            var p = new NativeShaderProfile();
            p.choose(preset);
            p.water = false; p.exposure = 1.13f;
            var copy = json.fromJson(json.toJson(p), NativeShaderProfile.class).normalize();
            check(copy.preset == p.preset && copy.last == p.last && copy.sameValues(p), "round trip " + preset);
        }
        var bad = json.fromJson("{\"preset\":\"EXTREME\",\"last\":\"OFF\",\"shadowQuality\":\"?\",\"warmth\":99,\"exposure\":-4,\"haze\":\"NaN\",\"future\":[1]}", NativeShaderProfile.class).normalize();
        check(bad.preset == Preset.OFF && bad.last == Preset.BALANCED && bad.shadowQuality == ShadowQuality.BALANCED, "unknown names are safe");
        check(bad.warmth == 1 && bad.exposure == 0.6f && bad.haze == 0.3f, "numbers are bounded");
        check(json.fromJson("{}", NativeShaderProfile.class).normalize().sameValues(new NativeShaderProfile()), "missing values use the defaults");
    }

    private static void iris() {
        check(!new ShaderPackGuard(null).update(), "no Iris, nothing to yield to");
        boolean[] pack = {false};
        int[] asked = {0};
        var guard = new ShaderPackGuard(() -> { asked[0]++; return pack[0]; });
        check(!guard.update(), "Iris without a pack");
        pack[0] = true;
        check(guard.update() && guard.yielding() && !guard.unknown(), "yields at once");
        pack[0] = false;
        check(!guard.update(), "and returns");
        int[] tries = {0};
        var broken = new ShaderPackGuard(() -> { tries[0]++; throw new NoSuchMethodException("changed"); });
        check(broken.update() && broken.update() && broken.unknown() && tries[0] == 1, "an unreadable Iris keeps the module off, asked once");
        var real = ShaderPackGuard.forIris(true);
        check(real.update() == real.yielding(), "the real Iris API is asked through the same guard");
    }

    private static void frame() {
        var f = new NativeShaderFrame();
        check(f.finite() && NativeShaderFrame.BYTES == 1120, "size");
        check(f.values[NativeShaderFrame.SHADOW] == 1 && f.values[NativeShaderFrame.SHADOW + 3] == 0 && f.values[NativeShaderFrame.WATER] == 0
            && f.values[NativeShaderFrame.KEY] == 1, "neutral leaves Better Shadows as they are");
        for (int i = 0; i < f.values.length; i++) f.values[i] = i;
        var bytes = ByteBuffer.allocate(NativeShaderFrame.BYTES).order(ByteOrder.nativeOrder());
        f.write(bytes);
        check(!bytes.hasRemaining() && bytes.getFloat(NativeShaderFrame.COOL_COLORS * 4) == NativeShaderFrame.COOL_COLORS, "written in order");
        f.values[7] = Float.NaN;
        check(!f.finite(), "a bad number is caught");
        // Column-major, as GLSL reads it.
        var m = new org.joml.Matrix4f().translation(3, 4, 5);
        f.inverse(m);
        check(f.values[12] == 3 && f.values[13] == 4 && f.values[14] == 5, "matrix order");
        // Reversed depth, both clip conventions: a point must come back from its own pixel.
        for (boolean zeroToOne : new boolean[] {true, false}) {
            var projection = new org.joml.Matrix4f().setPerspective(1.2f, 1.6f, 512f, 0.05f, zeroToOne);
            var view = new org.joml.Matrix4f().rotateX(0.3f).rotateY(2.1f);
            var vp = new org.joml.Matrix4f(projection).mul(view);
            var point = new org.joml.Matrix4f(view).invert().transformPosition(new org.joml.Vector3f(3, -2, -20));
            var clip = new org.joml.Vector4f(point, 1).mul(vp);
            float stored = zeroToOne ? clip.z / clip.w : clip.z / clip.w * 0.5f + 0.5f;
            var h = new org.joml.Vector4f(clip.x / clip.w, clip.y / clip.w, zeroToOne ? stored : stored * 2 - 1, 1).mul(new org.joml.Matrix4f(vp).invert());
            near(1 / h.w, 20, 0.02f, "eye depth");
            near(new org.joml.Vector3f(h.x / h.w, h.y / h.w, h.z / h.w).distance(point), 0, 0.02f, "position from depth");
        }
    }

    /** The Java copy of the shader arithmetic is only worth testing while it is a copy. */
    private static void shaderText() throws Exception {
        String glsl = Files.readString(Path.of("src/main/resources/assets/fellesvisuals/shaders/include/native_shader_math.glsl"));
        String java = Files.readString(Path.of("src/main/java/dev/felle/visuals/nativeshader/NativeShaderMath.java"));
        for (String[] pair : new String[][] {{"float nsRamp(", "float ramp("}, {"float nsFalloff(", "float falloff("}, {"float nsTone(", "float tone("},
            {"float nsAbsorb(", "float absorb("}, {"float nsFilm(", "float film("}})
            check(body(glsl, pair[0]).equals(body(java, pair[1])), pair[0] + " differs from its Java copy:\n" + body(glsl, pair[0]) + "\n" + body(java, pair[1]));
    }

    private static String body(String source, String start) {
        int from = source.indexOf('{', source.indexOf(start));
        return source.substring(from, source.indexOf("\n", source.indexOf("return", from))).replace("Math.", "").replaceAll("(\\d)f\\b", "$1")
            .replaceAll("(\\d)\\.0\\b", "$1").replaceAll("\\s+", "");
    }

    private static void ultra() {
        var p = new NativeShaderProfile();
        for (var plain : new Preset[] {Preset.LITE, Preset.BALANCED, Preset.RICH}) {
            p.choose(plain);
            check(!p.ssr && !p.volumetric && !p.filmic && !p.wideBloom && !p.sway && !p.deepLight && !p.deepContact && p.foam, plain + " keeps its own look");
        }
        check(p.warmth == 0.90f && p.coolShade == 0.75f && p.contactStrength == 0.75f && p.haze == 0.40f && p.bloom == 0.45f && p.reflection == 0.90f, "Rich is unchanged");
        p.choose(Preset.ULTRA);
        check(p.vivid() && p.shafts() && p.film() && p.wide() && p.mirror() && p.wind() && p.deepContact && p.post() && !p.adjusted(), "Ultra runs everything");
        // Each part can be switched off alone, and is noticed.
        p.ssr = false; check(!p.mirror() && p.water && p.adjusted(), "scene reflections alone"); p.choose(Preset.ULTRA);
        p.volumetric = false; check(!p.shafts() && p.rays(), "volumetric light alone"); p.choose(Preset.ULTRA);
        p.shadows = false; check(!p.shafts() && !p.wind() && p.rays(), "without a shadow map: screen rays, no wind"); p.choose(Preset.ULTRA);
        p.toneMapping = false; check(!p.film(), "film needs soft highlights"); p.choose(Preset.ULTRA);
        p.bloom = 0; check(!p.wide(), "no bloom, no wide glow"); p.choose(Preset.ULTRA);
        p.lighting = false; check(!p.vivid() && !p.leaves(), "no lighting, no vivid light"); p.choose(Preset.ULTRA);
        p.water = false; check(!p.mirror(), "no water, no reflections");
        // A file written before Ultra existed still counts as its plain preset.
        var saved = new Gson().fromJson("{\"preset\":\"RICH\",\"last\":\"RICH\",\"shadows\":true,\"lighting\":true,\"foliage\":true,\"contactShade\":true,\"blockLight\":true,"
            + "\"handLight\":true,\"coolLights\":true,\"atmosphere\":true,\"sunRays\":true,\"toneMapping\":true,\"water\":true,\"shadowQuality\":\"HIGH\",\"fineContact\":true,"
            + "\"warmth\":0.9,\"coolShade\":0.75,\"contactStrength\":0.75,\"haze\":0.4,\"bloom\":0.45,\"exposure\":1.0,\"reflection\":0.9}", NativeShaderProfile.class).normalize();
        check(saved.preset == Preset.RICH && !saved.adjusted(), "an older settings file");
        // The stronger colours stay as bright, as smooth and as valid as the plain ones over a whole day.
        float[] last = null;
        for (int i = 0; i <= 24000; i++) {
            double angle = i / 24000.0 * Math.PI * 2;
            var c = new LightingCurve();
            c.update((float) Math.cos(angle), -(float) Math.sin(angle), 0, 1.3f, 1.35f, 0.74f);
            near(luma(c.key), 1, 1e-4f, "vivid key brightness"); near(luma(c.fill), 1, 1e-4f, "vivid fill brightness");
            float[] now = {c.key[0], c.key[1], c.key[2], c.fill[0], c.fill[1], c.fill[2], c.shadow[0], c.shadow[1], c.shadow[2]};
            for (float v : now) check(Float.isFinite(v) && v >= 0 && v < 2.2f, "vivid range " + v);
            for (int j = 0; j < 3; j++) check(LightingCurve.SHADOW_CONTRAST * c.shadow[j] <= 1.00001f, "never more shade than light");
            if (last != null) for (int j = 0; j < now.length; j++) near(now[j], last[j], 0.006f, "no visible step at " + i);
            last = now;
        }
        var plain = at(0.5, 0, 0);
        var deep = new LightingCurve();
        deep.update(0.5f, 0, 0, 1, 1, 0.74f);
        check(luma(new float[] {deep.key[0] * (1 - 0.65f * deep.shadow[0]), deep.key[1] * (1 - 0.65f * deep.shadow[1]), deep.key[2] * (1 - 0.65f * deep.shadow[2])})
            < 0.85f * luma(new float[] {plain.key[0] * (1 - 0.65f * plain.shadow[0]), plain.key[1] * (1 - 0.65f * plain.shadow[1]), plain.key[2] * (1 - 0.65f * plain.shadow[2])}), "Ultra shade is deeper");
    }

    private static void absorption() {
        near(NativeShaderMath.absorb(0), 1, 0, "nothing in the way, nothing lost");
        near(NativeShaderMath.absorb(-5), 1, 0, "never brighter than the light that went in");
        float last = 2;
        for (int i = 0; i <= 64000; i++) {
            float x = i / 1000f, v = NativeShaderMath.absorb(x);
            check(v <= last && v > 0 && v <= 1, "always darker with depth");
            if (x < 1.5f) near(v, (float) Math.exp(-x), 0.03f, "close to the real law at " + x);
            last = v;
        }
        check(NativeShaderMath.absorb(0.30f) > 0.7f && NativeShaderMath.absorb(0.30f * 12) < 0.09f, "one block is clear, twelve are not");
    }

    private static void film() {
        for (float white : new float[] {0, 1, 1.19f, 1.4f, 1.9f}) {
            float last = -1;
            for (int i = -1000; i <= 8000; i++) {
                float x = i / 1000f, y = NativeShaderMath.film(x, white);
                check(Float.isFinite(y) && y >= 0 && y <= 1 && y >= last - 1e-6f, "film is monotonic and bounded at " + x + " for white " + white);
                if (x >= Math.max(white, 0.5f)) near(y, 1, 1e-5f, "white stays white");
                last = y;
            }
        }
        near(NativeShaderMath.film(0, 1.2f), 0, 0, "black stays black");
    }

    /** Every wave of native_water.glsl, read from the file, so an edit cannot break their wrap. */
    private static void water() throws Exception {
        String glsl = Files.readString(Path.of("src/main/resources/assets/fellesvisuals/shaders/include/native_water.glsl"));
        var waves = java.util.regex.Pattern.compile("nsWave\\(place, vec2\\((-?[\\d.]+), (-?[\\d.]+)\\), (-?[\\d.]+), ([^,]+), ([\\d.]+), footprint\\)").matcher(glsl);
        int count = 0;
        double steepest = 0;
        while (waves.find()) {
            for (int i = 1; i <= 3; i++) check(Double.parseDouble(waves.group(i)) % 1 == 0, "whole turns and beats, or the wave jumps when it wraps: " + waves.group());
            double x = Double.parseDouble(waves.group(1)), z = Double.parseDouble(waves.group(2)), beats = Double.parseDouble(waves.group(3)), size = Double.parseDouble(waves.group(5));
            // The same phase at both ends of the wrapped position and time.
            for (double at : new double[] {0, 17.3, 201.9}) near((float) Math.cos((at * x + 256 * z) * 0.02454369 + 64 * beats * 0.09817477), (float) Math.cos(at * x * 0.02454369), 0.002f, "seamless wrap");
            steepest += size * (count < 2 ? 1.2 : 1);
            check(256 / Math.hypot(x, z) > 0.25, "no wave narrower than four pixels of a block");
            count++;
        }
        check(count == 9, count + " waves");
        check(steepest * 0.26 < 0.62, "the surface never folds: " + steepest * 0.26);
    }

    private static void sway() throws Exception {
        // As native_sway.glsl: corners that share a place move together, roots stay, and distance ends it before the cut.
        String glsl = Files.readString(Path.of("src/main/resources/assets/fellesvisuals/shaders/include/native_sway.glsl"));
        check(glsl.contains("dot(position, position) > 6400.0") && glsl.contains("nsRamp(length(position), 48.0, 78.0)"), "fades out before it is cut off");
        near(1 - NativeShaderMath.ramp(80, 48, 78), 0, 0, "still at the cut");
        double reach = 0.075 * 1.7;
        check(reach * (0.75 + 0.25 + 0.35 + 0.40) < 0.23, "a plant never leans further than a quarter of a block");
        check(0.035 * 1.7 < 0.0626, "leaves move less than a texel, even in rain");
        check(NativeShaderFrame.SWAY_RECTS + 4 * NativeShaderFrame.SWAY_COUNT == NativeShaderFrame.FLOATS && new NativeShaderFrame().values[NativeShaderFrame.SWAY_KINDS + 3] == 0, "a neutral block moves nothing");
    }

    private static void shadowSwitch() {
        for (var preset : new Preset[] {Preset.OFF, Preset.LITE, Preset.ULTRA}) for (boolean own : new boolean[] {false, true}) {
            var look = new NativeShaderProfile(); look.choose(preset);
            var sky = new dev.felle.visuals.SkySettings(); sky.betterShadows = own;
            var one = new dev.felle.visuals.lighting.ShadowSwitch(look, sky);
            String when = preset + ", older switch " + own;
            check(one.on() == (own || look.enabled() && look.shadows), "shows what is drawn: " + when);
            boolean plan = look.shadows;
            one.set(false);
            check(!one.on() && !sky.betterShadows, "off is off: " + when);
            if (preset == Preset.OFF) check(look.shadows == plan, "a look that is not running keeps its choice");
            one.set(true);
            check(one.on() && sky.betterShadows == (preset == Preset.OFF), "on again, in the right place: " + when);
            one.quality(ShadowQuality.HIGH);
            check(one.quality() == ShadowQuality.HIGH && sky.shadowQuality == ShadowQuality.HIGH && look.shadowQuality == ShadowQuality.HIGH, "one quality: " + when);
        }
    }

    private static void allocation() {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        var curve = new LightingCurve();
        var f = new NativeShaderFrame();
        var bytes = ByteBuffer.allocateDirect(NativeShaderFrame.BYTES).order(ByteOrder.nativeOrder());
        var guard = new ShaderPackGuard(() -> false);
        long before = 0;
        for (int i = 0; i < 60000; i++) {
            if (i == 50000) before = bean.getCurrentThreadAllocatedBytes();
            curve.update((float) Math.cos(i * 0.001), (float) Math.sin(i * 0.001), 0, 0.6f, 0.6f);
            f.neutral();
            f.put(NativeShaderFrame.KEY, curve.key, 0);
            f.put(NativeShaderFrame.SHADOW, curve.shadow, 1);
            if (f.finite()) f.write(bytes.clear());
            guard.update();
        }
        long used = bean.getCurrentThreadAllocatedBytes() - before;
        check(used < 1024, "10,000 frames allocated " + used + " bytes");
    }
}
