package dev.felle.visuals.nativeshader;

import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.spvc.SpvcReflectedResource;

/**
 * Takes every native shader variant down both of Minecraft's compile paths without a graphics device: GLSL to SPIR-V
 * (what Vulkan runs), then SPIR-V to GLSL 3.30 (what OpenGL runs), and compiles that result again as OpenGL 4.1 core,
 * the newest version macOS offers. The parameter block's offsets are read back from the compiled shaders.
 */
public final class NativeShaderPipelineTests {
    private static final Path SHADERS = Path.of("src/main/resources/assets/fellesvisuals/shaders");
    private static final String[] MEMBERS = {"InverseViewProjection", "Frame", "SunDir", "KeyColor", "FillColor", "ShadowTint", "Horizon", "Zenith", "Haze",
        "Occlusion", "HandLight", "Tone", "Glow", "SunScreen", "Water", "WaterStill", "WaterFlow", "CameraWrap", "CoolLights", "CoolColors",
        "ViewProjection", "Lagoon", "Grade", "Dive", "Sway", "SwayKinds", "SwayRects"};
    private static final int[] FLOATS = {NativeShaderFrame.INVERSE, NativeShaderFrame.FRAME, NativeShaderFrame.SUN_DIR, NativeShaderFrame.KEY,
        NativeShaderFrame.FILL, NativeShaderFrame.SHADOW, NativeShaderFrame.HORIZON, NativeShaderFrame.ZENITH, NativeShaderFrame.HAZE, NativeShaderFrame.OCCLUSION,
        NativeShaderFrame.HAND, NativeShaderFrame.TONE, NativeShaderFrame.GLOW, NativeShaderFrame.SUN_SCREEN, NativeShaderFrame.WATER, NativeShaderFrame.WATER_STILL,
        NativeShaderFrame.WATER_FLOW, NativeShaderFrame.CAMERA, NativeShaderFrame.COOL_LIGHTS, NativeShaderFrame.COOL_COLORS, NativeShaderFrame.FORWARD, NativeShaderFrame.LAGOON,
        NativeShaderFrame.GRADE, NativeShaderFrame.DIVE, NativeShaderFrame.SWAY, NativeShaderFrame.SWAY_KINDS, NativeShaderFrame.SWAY_RECTS};
    private static int checked;
    private static final List<String> blocks = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Path dump = args.length > 0 ? Path.of(args[0]) : null;
        var variants = new LinkedHashMap<String, String[]>();
        variants.put("fullscreen.vsh", new String[] {""});
        variants.put("native_post.fsh", new String[] {"NATIVE_OCCLUSION", "NATIVE_GLOW", "NATIVE_GLOW;NATIVE_VOLUME", "NATIVE_DOWN", "NATIVE_BLUR_X", "NATIVE_BLUR_Y", "NATIVE_COMPOSITE"});
        for (String shader : new String[] {"native_water", "sun_shadow"}) for (String stage : new String[] {".vsh", ".fsh"})
            variants.put(shader + stage, shader.equals("native_water") ? new String[] {"ALPHA_CUTOUT 0.1", "ALPHA_CUTOUT 0.1;MULTIDRAW_TERRAIN"}
                : new String[] {"", "MULTIDRAW_TERRAIN", "ALPHA_CUTOUT 0.5", "ALPHA_CUTOUT 0.5;MULTIDRAW_TERRAIN", "SHADOW_CASTER", "SHADOW_CASTER;ALPHA_CUTOUT 0.5", "SHADOW_CASTER;ALPHA_CUTOUT 0.5;MULTIDRAW_TERRAIN"});
        String sodium = "USE_FOG;USE_VERTEX_COMPRESSION";
        // The camera offset macro belongs to newer Sodium, whose own include declares the uniform it needs.
        for (String stage : new String[] {".vsh", ".fsh"}) {
            variants.put("sodium_native_water" + stage, new String[] {sodium + ";ALPHA_CUTOUT 0.01"});
            variants.put("sodium_sun_shadow" + stage, new String[] {sodium, sodium + ";ALPHA_CUTOUT 0.5", sodium + ";SHADOW_CASTER"});
            variants.put("sodium_sun_depth" + stage, new String[] {"USE_VERTEX_COMPRESSION", "USE_VERTEX_COMPRESSION;CUTOUT"});
        }
        long compiler = Shaderc.shaderc_compiler_initialize();
        try {
            for (var entry : variants.entrySet()) {
                String file = entry.getKey(), text = Files.readString(SHADERS.resolve("core").resolve(file)).replace("\r\n", "\n");
                boolean vertex = file.endsWith(".vsh");
                for (String defines : entry.getValue()) {
                    var header = new StringBuilder("#version 330\n");
                    for (String define : defines.split(";")) if (!define.isEmpty()) header.append("#define ").append(define).append('\n');
                    String name = file + " [" + defines + "]", source = expand(text.replace("#version 330\n", header.toString()));
                    if (!vertex && file.contains("native")) audit(name, source);
                    check(compiler, name, source, vertex, dump);
                }
            }
            audit();
        } finally { Shaderc.shaderc_compiler_release(compiler); }
        // Everything that is lit, mirrored or moved must really read the block; only the solid caster and the blurs need not.
        if (blocks.size() != 19) throw new AssertionError("The parameter block is read by " + blocks.size() + ": " + blocks);
        for (String cutout : new String[] {"sun_shadow.vsh [SHADOW_CASTER;ALPHA_CUTOUT 0.5]", "sun_shadow.vsh [ALPHA_CUTOUT 0.5]",
            "sodium_sun_depth.vsh [USE_VERTEX_COMPRESSION;CUTOUT]"})
            if (!blocks.contains(cutout)) throw new AssertionError(cutout + " does not sway, so shadows and leaves would part");
        System.out.println(checked + " shader variants passed SPIR-V, GLSL 3.30 and GL 4.1 core; block layout matched in " + blocks.size() + " " + blocks);
    }

    private static void check(long compiler, String name, String source, boolean vertex, Path dump) throws Exception {
        int kind = vertex ? Shaderc.shaderc_vertex_shader : Shaderc.shaderc_fragment_shader;
        long options = Shaderc.shaderc_compile_options_initialize();
        Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
        Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
        long result = Shaderc.shaderc_compile_into_spv(compiler, source, kind, name, "main", options);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            require(name, result);
            IntBuffer words = Shaderc.shaderc_result_get_bytes(result).asIntBuffer();
            PointerBuffer pointer = stack.mallocPointer(1);
            ok(Spvc.spvc_context_create(pointer), name);
            long context = pointer.get(0);
            try {
                ok(Spvc.spvc_context_parse_spirv(context, words, words.remaining(), pointer), name);
                long ir = pointer.get(0);
                ok(Spvc.spvc_context_create_compiler(context, Spvc.SPVC_BACKEND_GLSL, ir, Spvc.SPVC_CAPTURE_MODE_COPY, pointer), name);
                long cross = pointer.get(0);
                layout(stack, cross, name);
                String gl = translate(context, cross, 330, false, name);
                for (String modern : new String[] {"layout(binding", "std430", "imageLoad", "textureGather", "gl_DrawID", "420pack"})
                    if (gl.contains(modern)) throw new AssertionError(name + " needs more than OpenGL 4.1: " + modern);
                openGl(compiler, name + " as OpenGL", gl.replace("#version 330", "#version 410 core"), kind);
                if (dump != null && (name.startsWith("native_post") || name.startsWith("fullscreen"))) {
                    ok(Spvc.spvc_context_create_compiler(context, Spvc.SPVC_BACKEND_GLSL, ir, Spvc.SPVC_CAPTURE_MODE_COPY, pointer), name);
                    Files.createDirectories(dump);
                    Files.writeString(dump.resolve(name.replaceAll("[^A-Za-z_]+", "_") + ".glsl"), translate(context, pointer.get(0), 300, true, name));
                }
            } finally { Spvc.spvc_context_destroy(context); }
        } finally {
            Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options);
        }
        checked++;
    }

    private static String translate(long context, long cross, int version, boolean es, String name) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pointer = stack.mallocPointer(1);
            ok(Spvc.spvc_compiler_create_compiler_options(cross, pointer), name);
            long options = pointer.get(0);
            ok(Spvc.spvc_compiler_options_set_uint(options, Spvc.SPVC_COMPILER_OPTION_GLSL_VERSION, version), name);
            ok(Spvc.spvc_compiler_options_set_bool(options, Spvc.SPVC_COMPILER_OPTION_GLSL_ES, es), name);
            ok(Spvc.spvc_compiler_options_set_bool(options, Spvc.SPVC_COMPILER_OPTION_GLSL_ENABLE_420PACK_EXTENSION, false), name);
            ok(Spvc.spvc_compiler_options_set_bool(options, Spvc.SPVC_COMPILER_OPTION_FLATTEN_MULTIDIMENSIONAL_ARRAYS, true), name);
            ok(Spvc.spvc_compiler_install_compiler_options(cross, options), name);
            var out = stack.mallocPointer(1);
            int status = Spvc.spvc_compiler_compile(cross, out);
            if (status != 0) throw new AssertionError(name + ": " + Spvc.spvc_context_get_last_error_string(context));
            return out.getStringUTF8(0);
        }
    }

    /** glslang as a plain OpenGL front end, with the 4.1 core rules. */
    private static void openGl(long compiler, String name, String source, int kind) {
        long options = Shaderc.shaderc_compile_options_initialize();
        Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_opengl, Shaderc.shaderc_env_version_opengl_4_5);
        Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options, true);
        Shaderc.shaderc_compile_options_set_auto_map_locations(options, true);
        long result = Shaderc.shaderc_compile_into_spv(compiler, source, kind, name, "main", options);
        try { require(name, result); }
        finally {
            Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options);
        }
    }

    private static void layout(MemoryStack stack, long cross, String name) {
        PointerBuffer pointer = stack.mallocPointer(1), size = stack.mallocPointer(1);
        ok(Spvc.spvc_compiler_create_shader_resources(cross, pointer), name);
        var list = stack.mallocPointer(1);
        ok(Spvc.spvc_resources_get_resource_list_for_type(pointer.get(0), Spvc.SPVC_RESOURCE_TYPE_UNIFORM_BUFFER, list, size), name);
        if (size.get(0) == 0) return;
        for (var resource : SpvcReflectedResource.create(list.get(0), (int) size.get(0))) {
            if (!resource.nameString().contains("NativeShaderData")) continue;
            long type = Spvc.spvc_compiler_get_type_handle(cross, resource.base_type_id());
            int count = Spvc.spvc_type_get_num_member_types(type);
            if (count != MEMBERS.length) throw new AssertionError(name + ": " + count + " block members");
            IntBuffer offset = stack.mallocInt(1);
            for (int i = 0; i < count; i++) {
                String member = Spvc.spvc_compiler_get_member_name(cross, resource.base_type_id(), i);
                ok(Spvc.spvc_compiler_type_struct_member_offset(cross, type, i, offset), name);
                if (!MEMBERS[i].equals(member) || offset.get(0) != FLOATS[i] * 4)
                    throw new AssertionError(name + ": " + member + " at " + offset.get(0) + ", Java writes " + MEMBERS[i] + " at " + FLOATS[i] * 4);
            }
            PointerBuffer bytes = stack.mallocPointer(1);
            ok(Spvc.spvc_compiler_get_declared_struct_size(cross, type, bytes), name);
            if (bytes.get(0) != NativeShaderFrame.BYTES) throw new AssertionError(name + ": block is " + bytes.get(0) + " bytes");
            blocks.add(name);
        }
    }

    /** Operations with undefined results for ordinary input must not appear at all, or only with a guard on the same line. */
    private static void audit(String name, String expanded) {
        if (!expanded.contains("NativeShaderData")) throw new AssertionError(name + " does not read the shared block");
    }

    private static void audit() throws Exception {
        List<Path> own = new ArrayList<>();
        for (String file : new String[] {"core/native_post.fsh", "core/native_water.fsh", "core/native_water.vsh", "core/sodium_native_water.fsh", "core/sodium_native_water.vsh",
            "include/native_shader_data.glsl", "include/native_shader_math.glsl", "include/native_water.glsl", "include/native_foliage.glsl", "include/native_sway.glsl"}) own.add(SHADERS.resolve(file));
        Map<String, Pattern> guarded = Map.of("sqrt", Pattern.compile("sqrt\\((max|clamp)\\(|sqrt\\(square \\+ 0\\.0025\\)"),
            "inversesqrt", Pattern.compile("inversesqrt\\(max\\("));
        for (Path path : own) for (String raw : Files.readAllLines(path)) {
            String line = raw.replaceFirst("//.*", "");
            for (String banned : new String[] {"pow(", "log(", "log2(", "exp(", "acos(", "asin(", "atan(", "tan(", "smoothstep(", "dFdxFine", "textureGather", "texture("})
                // A vertex shader has no derivatives, so an implicit level is well defined there.
                if (line.contains(banned) && !(banned.equals("texture(") && path.toString().endsWith(".vsh"))) throw new AssertionError(path + " uses " + banned + " in: " + raw);
            var roots = Pattern.compile("(inversesqrt|sqrt)\\(").matcher(line);
            while (roots.find()) if (!guarded.get(roots.group(1)).matcher(line.substring(roots.start())).lookingAt())
                throw new AssertionError(path + ": unguarded root in: " + raw);
            if (line.contains("normalize(") && !line.contains("normalize(vec3(-slope.x, 1.0, -slope.y))"))
                throw new AssertionError(path + ": normalize of a possibly zero vector in: " + raw);
        }
    }

    private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \t]*#include <([a-z]+):([^>]+)>[ \t]*$");

    static String expand(String source) throws Exception {
        var matcher = INCLUDE.matcher(source);
        var out = new StringBuilder();
        while (matcher.find()) {
            String text;
            if (matcher.group(1).equals("fellesvisuals")) text = Files.readString(SHADERS.resolve("include").resolve(matcher.group(2)));
            else try (var in = NativeShaderPipelineTests.class.getClassLoader().getResourceAsStream("assets/" + matcher.group(1) + "/shaders/include/" + matcher.group(2))) {
                if (in == null) throw new AssertionError("Missing include " + matcher.group());
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            matcher.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(expand(text.replace("\r\n", "\n"))));
        }
        return matcher.appendTail(out).toString();
    }

    private static void require(String name, long result) {
        if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success)
            throw new AssertionError(name + "\n" + Shaderc.shaderc_result_get_error_message(result));
    }

    private static void ok(int status, String name) { if (status != 0) throw new AssertionError(name + ": SPIRV-Cross error " + status); }
}
