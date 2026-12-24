package dev.felle.visuals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.regex.Pattern;
import java.nio.file.Files;
import java.nio.file.Path;
import org.lwjgl.util.shaderc.Shaderc;

/** GPU-free GLSL parsing regression; this does not validate final driver pipeline linking. */
public final class SkyShaderCompileTest {
    /** -Dfellesvisuals.shaders=folder checks the processed shaders of a finished build instead of the sources. */
    private static final Path SHADERS = Path.of(System.getProperty("fellesvisuals.shaders", "src/main/resources/assets/fellesvisuals/shaders/core"));

    public static void main(String[] args) throws Exception {
        // The sky source is larger than LWJGL's 64 KB stack, which shaderc's string arguments go through. Set before the first use.
        org.lwjgl.system.Configuration.STACK_SIZE.set(1024);
        long compiler = Shaderc.shaderc_compiler_initialize();
        if (compiler == 0L) throw new IllegalStateException("Could not initialize native shaderc compiler");
        try {
            long options = Shaderc.shaderc_compile_options_initialize();
            if (options == 0L) throw new IllegalStateException("Could not initialize shaderc options");
            try {
                // Match Minecraft 26.3 GlslCompiler.createBaseShaderOptions(). Its optional
                // device macros are unused by these shaders; no graphics device is required.
                Shaderc.shaderc_compile_options_set_target_env(options,
                        Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
                Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
                Shaderc.shaderc_compile_options_set_preserve_bindings(options, false);
                Shaderc.shaderc_compile_options_set_generate_debug_info(options);
                Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_zero);

                Path vertex = SHADERS.resolve("premium_sky.vsh");
                Path fragment = SHADERS.resolve("premium_sky.fsh");
                compile(compiler, options, vertex.toString(), Files.readString(vertex), Shaderc.shaderc_vertex_shader, true);
                String skySource = Files.readString(fragment);
                checkStarPattern(skySource, 4);
                checkStarPattern(skySource, 8);
                compile(compiler, options, fragment.toString(), skySource, Shaderc.shaderc_fragment_shader, true);
                // Check the shared art path and the per-style fallback pipelines.
                compile(compiler, options, fragment + " shared artwork",
                    skySource.replace("#version 330", "#version 330\n#define SKY_ART\n#define SKY_ART_ONLY\n#define SHARED_PROJECTION"), Shaderc.shaderc_fragment_shader, true);
                for (SkyStyle style : SkyStyle.values()) if (SkyArt.supports(style))
                    compile(compiler, options, fragment + " " + style, skySource.replace("#version 330", "#version 330\n#define SKY_ART\n#define SHARED_PROJECTION\n#define SKY_STYLE "
                        + style.ordinal()), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " reflected artwork",
                    skySource.replace("#version 330", "#version 330\n#define SKY_ART\n#define PLANAR_REFLECTION"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " ENVIRONMENT_MAP",
                    skySource.replace("#version 330", "#version 330\n#define ENVIRONMENT_MAP"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " shared projection",
                    skySource.replace("#version 330", "#version 330\n#define SHARED_PROJECTION"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " shared projection cached",
                    skySource.replace("#version 330", "#version 330\n#define SHARED_PROJECTION\n#define CLOUD_CACHE_READ"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " PLANAR_REFLECTION",
                    skySource.replace("#version 330", "#version 330\n#define PLANAR_REFLECTION"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " CLOUD_CACHE_WRITE",
                    skySource.replace("#version 330", "#version 330\n#define CLOUD_CACHE_WRITE"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " CLOUD_CACHE_READ",
                    skySource.replace("#version 330", "#version 330\n#define CLOUD_CACHE_READ"), Shaderc.shaderc_fragment_shader, true);
                compile(compiler, options, fragment + " reflected sky layer",
                    skySource.replace("#version 330", "#version 330\n#define PLANAR_REFLECTION\n#define CLOUD_CACHE_READ"), Shaderc.shaderc_fragment_shader, true);
                Path resolveVertex = SHADERS.resolve("sky_supersample_resolve.vsh");
                Path resolveFragment = SHADERS.resolve("sky_supersample_resolve.fsh");
                compile(compiler, options, resolveVertex.toString(), Files.readString(resolveVertex), Shaderc.shaderc_vertex_shader, true);
                compile(compiler, options, resolveFragment.toString(), Files.readString(resolveFragment), Shaderc.shaderc_fragment_shader, true);

                Path arenaVertex = SHADERS.resolve("iron_arena.vsh");
                compile(compiler, options, arenaVertex.toString(), expandMinecraftIncludes(Files.readString(arenaVertex)),
                        Shaderc.shaderc_vertex_shader, true);
                Path arenaFragment = SHADERS.resolve("iron_arena.fsh");
                String arenaSource = expandMinecraftIncludes(Files.readString(arenaFragment));
                var variants = new java.util.ArrayList<>(java.util.List.of("MIST", "MIST\n#define SAKURA"));
                for (var material : dev.felle.visuals.pvp.ArenaStyle.values()) {
                    String own = material.define == null ? "" : material.define;
                    variants.add(own);
                    if (material.reflectsEntities()) variants.add("ENTITY_REFLECTION" + (own.isEmpty() ? "" : "\n#define " + own));
                }
                for (String define : variants) {
                    String variant = define.isEmpty() ? arenaSource : arenaSource.replace("#version 330", "#version 330\n#define " + define);
                    compile(compiler, options, arenaFragment + " " + define, variant, Shaderc.shaderc_fragment_shader, true);
                }

                for (String file : new String[] {"sakura_petals.vsh", "sakura_petals.fsh", "snowfall.vsh", "weather_puddle.vsh", "weather_puddle.fsh",
                        "cosmetic_surface.vsh", "cosmetic_surface.fsh", "cosmetic_fx.vsh", "cosmetic_fx.fsh", "aura.vsh", "aura.fsh", "ambience_post.vsh", "ambience_post.fsh", "fullscreen.vsh",
                        "rain_droplet.fsh", "portal_surface.vsh", "portal_surface.fsh", "portal_gui.vsh", "portal_cape.vsh"}) {
                    Path petal = SHADERS.resolve(file);
                    compile(compiler, options, file, expandMinecraftIncludes(Files.readString(petal)),
                        file.endsWith(".vsh") ? Shaderc.shaderc_vertex_shader : Shaderc.shaderc_fragment_shader, true);
                }
                // The Portal Lab draws the same fragment shader in the GUI, with PORTAL_GUI defined.
                String portal = expandMinecraftIncludes(Files.readString(SHADERS.resolve("portal_surface.fsh")))
                    .replaceFirst("#extension GL_ARB_separate_shader_objects : require", "$0" + System.lineSeparator() + "#define PORTAL_GUI");
                compile(compiler, options, "portal_surface.fsh (GUI)", portal, Shaderc.shaderc_fragment_shader, true);
                // The Open sky arena floor is its own branch of the arena shader.
                String openSky = expandMinecraftIncludes(Files.readString(SHADERS.resolve("iron_arena.fsh")))
                    .replaceFirst("#extension GL_ARB_separate_shader_objects : require", "$0" + System.lineSeparator() + "#define OPEN_SKY");
                compile(compiler, options, "iron_arena.fsh (open sky)", openSky, Shaderc.shaderc_fragment_shader, true);
                Path precipitation = SHADERS.resolve("premium_precipitation.fsh");
                String precipitationSource = Files.readString(precipitation);
                // The rain texture peaks at 54/255 alpha; normal distance/opacity gives vertex alpha ~0.31.
                // Vanilla's 0.1 cutoff discards every such fragment. Keep the subtle rain visible.
                var cutoff = Pattern.compile("color\\.a\\s*<\\s*([0-9.]+)").matcher(precipitationSource);
                if (!cutoff.find() || Double.parseDouble(cutoff.group(1)) >= 54.0 / 255.0 * 0.31)
                    throw new AssertionError("Premium rain alpha cutoff would discard the reference silver rain");
                compile(compiler, options, precipitation.toString(), expandMinecraftIncludes(precipitationSource),
                        Shaderc.shaderc_fragment_shader, true);

                // A reserved GLSL identifier caused an actual sky fallback. Ensure parse
                // failures cannot silently pass this harness even when Java assertions are off.
                compile(compiler, options, "reserved-identifier-regression.fsh", """
                        #version 330
                        #extension GL_ARB_separate_shader_objects : require
                        layout(location = 0) out vec4 fragColor;
                        void main() { float filter = 1.0; fragColor = vec4(filter); }
                        """, Shaderc.shaderc_fragment_shader, false);
            } finally {
                Shaderc.shaderc_compile_options_release(options);
            }
        } finally {
            Shaderc.shaderc_compiler_release(compiler);
        }
        System.out.println("Sky shader compile tests passed (GLSL/SPIR-V parsing; no GPU pipeline validation)");
    }

    /** Every subpixel row and column should be used once, with the centroid on the pixel centre. */
    private static void checkStarPattern(String source, int taps) {
        int start = source.indexOf("const vec2 RGSS" + taps + "[");
        if (start < 0) throw new AssertionError("Missing " + taps + "-tap star pattern");
        var points = Pattern.compile("vec2\\(\\s*([-0-9.]+)\\s*,\\s*([-0-9.]+)\\s*\\)")
            .matcher(source.substring(start, source.indexOf(");", start)));
        int rows = 0, columns = 0, count = 0;
        double sumX = 0, sumY = 0;
        while (points.find()) {
            double x = Double.parseDouble(points.group(1)), y = Double.parseDouble(points.group(2));
            if (Math.abs(x) >= 0.5 || Math.abs(y) >= 0.5) throw new AssertionError("Tap outside pixel");
            rows |= 1 << (int) ((0.5 + y) * taps);
            columns |= 1 << (int) ((0.5 + x) * taps);
            sumX += x;
            sumY += y;
            count++;
        }
        if (count != taps || Integer.bitCount(rows) != taps || Integer.bitCount(columns) != taps
                || Math.abs(sumX) > 1e-6 || Math.abs(sumY) > 1e-6)
            throw new AssertionError("Uneven " + taps + "-tap star pattern");
    }

    /** Resolve real engine include resources from the Minecraft runtime classpath, not test stubs. */
    private static String expandMinecraftIncludes(String source) throws IOException {
        var matcher = Pattern.compile("(?m)^[ \t]*#include <minecraft:([^>]+)>\\r?$").matcher(source);
        StringBuilder expanded = new StringBuilder();
        while (matcher.find()) {
            String resource = "/assets/minecraft/shaders/include/" + matcher.group(1);
            try (var stream = SkyShaderCompileTest.class.getResourceAsStream(resource)) {
                if (stream == null) throw new IOException("Missing Minecraft shader include: " + resource);
                String include = expandMinecraftIncludes(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                matcher.appendReplacement(expanded, java.util.regex.Matcher.quoteReplacement(include));
            }
        }
        matcher.appendTail(expanded);
        return expanded.toString();
    }

    private static void compile(long compiler, long options, String name, String source, int stage, boolean expectedSuccess) {
        long result = Shaderc.shaderc_compile_into_spv(compiler, source, stage, name, "main", options);
        if (result == 0L) throw new IllegalStateException("shaderc returned no compilation result for " + name);
        try {
            boolean success = Shaderc.shaderc_result_get_compilation_status(result) == Shaderc.shaderc_compilation_status_success;
            if (success != expectedSuccess) {
                throw new AssertionError(name + (expectedSuccess ? " failed GLSL compilation:\n" : " unexpectedly accepted reserved GLSL identifier:\n")
                        + Shaderc.shaderc_result_get_error_message(result));
            }
            if (success) {
                ByteBuffer spirv = Shaderc.shaderc_result_get_bytes(result);
                if (spirv == null || spirv.remaining() < 20 || spirv.order(ByteOrder.LITTLE_ENDIAN).getInt(spirv.position()) != 0x07230203)
                    throw new AssertionError(name + " produced no valid SPIR-V header");
            }
        } finally {
            Shaderc.shaderc_result_release(result);
        }
    }
}
