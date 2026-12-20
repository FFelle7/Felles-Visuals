package dev.felle.visuals;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33;
import org.lwjgl.stb.STBImageWrite;

/**
 * Development tool: renders the real premium_sky shaders offscreen (hidden SDL/OpenGL 3.3 window) to PNGs
 * for fast look-development without launching Minecraft. A dark terrain silhouette is drawn below the
 * horizon for composition. Not a test: run with ./gradlew skyPreview [-PpreviewArgs="out dir"].
 */
public final class SkyPreview {
    private static final Path SHADERS = Path.of("src/main/resources/assets/fellesvisuals/shaders/core");
    private static final int WIDTH = 1280, HEIGHT = 720;
    private static final int SKY_FLOATS = 16 + 19 * 4;

    /** {@code rain}/{@code flash}: storm inputs; {@code boltAzimuth} in degrees around the vertical axis. */
    private record Shot(String name, int style, float sunAngle, float yaw, float pitch, int detail, int steps, float coverage, float fov,
                        float rain, float flash, float boltAzimuth) {
        Shot(String name, int style, float sunAngle, float yaw, float pitch, int detail, int steps, float coverage, float fov) {
            this(name, style, sunAngle, yaw, pitch, detail, steps, coverage, fov, 0f, 0f, 0f);
        }
        Shot yawed(float degrees) { return new Shot(name, style, sunAngle, yaw + degrees, pitch, detail, steps, coverage, fov, rain, flash, boltAzimuth); }
    }

    public static void main(String[] args) throws Exception {
        boolean seamOnly = args.length > 0 && args[0].equals("--seams");
        boolean layers = args.length > 0 && args[0].equals("--layers");
        int pathArg = seamOnly || layers ? 1 : 0;
        Path out = Path.of(args.length > pathArg ? args[pathArg] : "build/sky-preview");
        Files.createDirectories(out);
        float noon = 0.35f, golden = 1.43f, dusk = 1.62f, night = (float) Math.PI - 0.25f;
        List<Shot> shots = new ArrayList<>();
        String[] styles = {"natural", "aurora", "cosmic", "galaxy"};
        for (int style : new int[] {0, 1, 3}) {
            shots.add(new Shot(styles[style] + "-night", style, night, 25, 18, 1, 48, 0.55f, 70));
            shots.add(new Shot(styles[style] + "-night-zenith", style, night, 25, 62, 1, 48, 0.0f, 70));
        }
        shots.add(new Shot("galaxy-night-real", 3, night, 25, 18, 3, 128, 0.0f, 70));
        shots.add(new Shot("aurora-night-clear", 1, night, 25, 22, 1, 48, 0.0f, 70));
        shots.add(new Shot("aurora-night-real", 1, night, 160, 14, 3, 128, 0.0f, 70));
        shots.add(new Shot("natural-noon", 0, noon, 25, 18, 1, 48, 0.55f, 70));
        shots.add(new Shot("natural-noon-real", 0, noon, 25, 18, 3, 128, 0.55f, 70));
        shots.add(new Shot("natural-golden-sunward", 0, golden, 75, 6, 1, 48, 0.55f, 70));
        shots.add(new Shot("natural-dusk-away", 0, dusk, -105, 8, 1, 48, 0.55f, 70));
        shots.add(new Shot("natural-dusk-sunward", 0, dusk, 75, 8, 1, 48, 0.55f, 70));
        shots.add(new Shot("natural-noon-overcast", 0, noon, 25, 18, 1, 48, 1.0f, 70));
        // Storms: the bolt is placed just right of the view centre (camera yaw 25 faces azimuth ~115 deg).
        shots.add(new Shot("storm-noon", 0, noon, 25, 14, 1, 48, 0.55f, 70, 1f, 0f, 0f));
        shots.add(new Shot("storm-noon-lightning", 0, noon, 25, 10, 1, 48, 0.55f, 70, 1f, 1f, 104f));
        shots.add(new Shot("storm-night-lightning", 0, night, 25, 10, 1, 48, 0.55f, 70, 1f, 1f, 104f));
        shots.add(new Shot("storm-horizon", 0, noon, 25, 3, 1, 48, 0.55f, 70, 1f, 0f, 0f));
        shots.add(new Shot("storm-noon-mistsky", 0, noon, 25, 30, 1, 48, 0.55f, 70, 1f, 0f, 0f));
        shots.add(new Shot("rain-golden-sunward", 0, golden, 75, 6, 1, 48, 0.55f, 70, 0.55f, 0f, 0f));
        for (String palette : new String[] {"green", "violet", "teal", "rose", "arctic"})
            shots.add(new Shot("aurora-" + palette, 1, night, 25, 22, 1, 48, 0.0f, 70));
        shots.add(new Shot("galaxy-hole", 3, night, 25, 30, 1, 48, 0.0f, 70));
        shots.add(new Shot("nebula", 4, night, 25, 28, 1, 48, 0.0f, 70));
        shots.add(new Shot("caustics", 5, night, 25, 40, 1, 48, 0.0f, 70));
        for (int i = 0; i < 6; i++) shots.add(new Shot("natural-meteor-" + i, 0, night, 40 + i * 50, 45, 1, 48, 0.0f, 90));
        shots.add(new Shot("sakura-day", 6, noon, 25, 18, 1, 48, 0.42f, 70));
        shots.add(new Shot("sakura-dusk", 6, golden, 75, 12, 1, 48, 0.42f, 70));
        shots.add(new Shot("sakura-night", 6, night, 25, 18, 1, 48, 0.42f, 70));
        shots.add(new Shot("sakura-clear", 6, noon, 25, 18, 1, 48, 0.0f, 70));
        for (int yaw = 0; yaw < 360; yaw += 90) {
            shots.add(new Shot("eclipse-" + yaw, 7, night, yaw, 14, 1, 48, 0.4f, 70));
        }
        for (String tint : new String[] {"gray", "pink", "red", "amber", "green", "blue", "violet"}) {
            shots.add(new Shot("nebula-tint-" + tint, 4, night, 25, 28, 1, 48, 0.0f, 70));
            shots.add(new Shot("caustics-tint-" + tint, 5, night, 25, 40, 1, 48, 0.0f, 70));
        }

        shots.add(new Shot("lightning", 9, night, 25, 30, 1, 48, 0.0f, 70));
        // Lightning wraps all the way round: the horizon band and the sky below it are the same violet.
        shots.add(new Shot("lightning-horizon", 9, night, 25, 4, 1, 48, 0.0f, 80));
        shots.add(new Shot("nebula-north", 4, night, 180, 24, 2, 64, 0.0f, 80));
        shots.add(new Shot("natural-morning", 0, 1.0f, -105, 14, 1, 48, 0.45f, 70));
        shots.add(new Shot("natural-noon-sunward", 0, 0.9f, 75, 30, 1, 48, 0.45f, 80));
        shots.add(new Shot("natural-sunset-clear", 0, 1.50f, 75, 8, 1, 48, 0.0f, 70));
        shots.add(new Shot("natural-twilight-away", 0, 1.66f, -105, 10, 1, 48, 0.0f, 70));
        shots.add(new Shot("natural-night-moon", 0, night, -75, 73, 1, 48, 0.0f, 12));
        shots.add(new Shot("natural-golden-clear", 0, golden, 75, 8, 1, 48, 0.0f, 70));
        shots.add(new Shot("natural-golden-away", 0, golden, -105, 14, 1, 48, 0.5f, 70));
        shots.add(new Shot("natural-night-clear", 0, night, 25, 30, 3, 128, 0.0f, 80));
        // Singularity (11) sits at a fixed azimuth: four headings plus a framed hero shot.
        for (int yaw = 0; yaw < 360; yaw += 90) {
            shots.add(new Shot("singularity-" + yaw, 11, night, yaw, 20, 1, 48, 0.0f, 80));
        }
        shots.add(new Shot("singularity-hero", 11, night, 180, 30, 3, 128, 0.0f, 60));
        // A night-only sky at noon must match its own midnight.
        shots.add(new Shot("nightonly-noon", 4, noon, 25, 28, 1, 48, 0.0f, 70));
        shots.add(new Shot("natural-rainbow", 0, 1.1f, -105, 16, 1, 48, 0.45f, 80, 0.3f, 0f, 0f));
        // The picture skies (12-17), each framed like its reference picture: facing its sun, moon or aurora.
        shots.add(new Shot("azure", 12, noon, 25, 22, 1, 48, 0.0f, 75));
        shots.add(new Shot("afterglow", 13, golden, 90, 20, 1, 48, 0.0f, 75));
        shots.add(new Shot("overcast", 14, noon, 25, 18, 1, 48, 0.0f, 75));
        shots.add(new Shot("daybreak", 15, 4.79f, 270, 22, 1, 48, 0.0f, 75));
        shots.add(new Shot("twilight", 16, 1.66f, 90, 24, 1, 48, 0.0f, 75));
        shots.add(new Shot("polar-night", 17, night, 180, 20, 1, 48, 0.0f, 75));
        // Every painted sky through the day, with volumetric clouds over its painted ones.
        String[] painted = {"azure", "afterglow", "overcast", "daybreak", "twilight", "polar"};
        for (int i = 0; i < painted.length; i++) {
            shots.add(new Shot("hours-" + painted[i] + "-day", 12 + i, noon, 25, 18, 1, 48, 0.45f, 75));
            shots.add(new Shot("hours-" + painted[i] + "-dusk", 12 + i, golden, 90, 14, 1, 48, 0.45f, 75));
            shots.add(new Shot("hours-" + painted[i] + "-night", 12 + i, night, 180, 20, 1, 48, 0.45f, 75));
        }
        // The recolourable skies: one shot per preset ("fx-<preset>"), plus the eclipse ring and Inferno without its eye.
        for (SkyPalette p : SkyPalette.values()) {
            if (p.owner == null) continue;
            String name = "fx-" + p.name().toLowerCase(Locale.ROOT);
            shots.add(new Shot(name, p.owner.ordinal(), night, 180, 22, 1, 48, 0.0f, 80));
            // Framed like the reference paintings: a level view with the horizon just below the middle.
            shots.add(new Shot(name + "-ref", p.owner.ordinal(), night, 180, 0, 1, 48, 0.0f, 68));
            if (p.owner == SkyStyle.ECLIPSE) shots.add(new Shot(name + "-ringed-ref", 7, night, 180, 0, 1, 48, 0, 68));
            if (p.owner == SkyStyle.INFERNO) shots.add(new Shot(name + "-noeye-ref", 18, night, 180, 0, 1, 48, 0, 68));
            for (int heading : new int[]{0, 90, 270})
                shots.add(new Shot(name + "-yaw" + heading, p.owner.ordinal(), night, heading, 25, 1, 48, 0, 85));
            shots.add(new Shot(name + "-below", p.owner.ordinal(), night, 90, -23, 1, 48, 0, 80));
            shots.add(new Shot(name + "-bottom", p.owner.ordinal(), night, 90, -89, 1, 48, 0, 90));
            shots.add(new Shot(name + "-top", p.owner.ordinal(), night, 180, 89, 1, 48, 0, 90));
            shots.add(new Shot(name + "-0x", p.owner.ordinal(), night, 180, 10, 1, 48, 0, 75));
            if (p.owner == SkyStyle.ECLIPSE) shots.add(new Shot(name + "-ringed", p.owner.ordinal(), night, 180, 22, 1, 48, 0.0f, 80));
            if (p.owner == SkyStyle.INFERNO) shots.add(new Shot(name + "-noeye", p.owner.ordinal(), night, 180, 22, 1, 48, 0.0f, 80));
        }
        shots.add(new Shot("fx-nebula-tint-turquoise", 4, night, 180, 0, 1, 48, 0, 68));
        shots.add(new Shot("fx-nebula-ref", SkyStyle.NEBULA.ordinal(), night, 180, 0, 1, 48, 0.0f, 68));
        shots.add(new Shot("fx-nebula-up", SkyStyle.NEBULA.ordinal(), night, 25, 28, 1, 48, 0.0f, 80));
        // SKY_SHOTS=<regex> renders only the matching shots (look-development and timing runs).
        String only = System.getenv("SKY_SHOTS");
        if (only != null && !only.isBlank()) shots.removeIf(shot -> !shot.name.matches(only));
        if (!SDLInit.SDL_Init(SDLInit.SDL_INIT_VIDEO)) throw new IllegalStateException("SDL video init failed");
        SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION, 3);
        SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_MINOR_VERSION, 3);
        SDLVideo.SDL_GL_SetAttribute(SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK, SDLVideo.SDL_GL_CONTEXT_PROFILE_CORE);
        long window = SDLVideo.SDL_CreateWindow("sky preview", 64, 64, SDLVideo.SDL_WINDOW_OPENGL | SDLVideo.SDL_WINDOW_HIDDEN);
        if (window == 0) throw new IllegalStateException("No SDL window");
        long context = SDLVideo.SDL_GL_CreateContext(window);
        if (context == 0 || !SDLVideo.SDL_GL_MakeCurrent(window, context)) throw new IllegalStateException("No OpenGL 3.3 context");
        GL.createCapabilities();
        try {
            bindNoise();
            int program = seamOnly ? seamProgram(args.length > 2 ? Path.of(args[2]) : SHADERS.resolve("premium_sky.fsh")) : program("");
            int block = GL33.glGetUniformBlockIndex(program, "SkyData");
            GL33.glUniformBlockBinding(program, block, 0);
            int ubo = GL33.glGenBuffers();
            int vao = GL33.glGenVertexArrays();
            int texture = GL33.glGenTextures();
            GL33.glBindTexture(GL33.GL_TEXTURE_2D, texture);
            GL33.glTexImage2D(GL33.GL_TEXTURE_2D, 0, seamOnly ? GL33.GL_RGBA32F : GL33.GL_RGBA8,
                    WIDTH, HEIGHT, 0, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            int fbo = GL33.glGenFramebuffers();
            GL33.glBindFramebuffer(GL33.GL_FRAMEBUFFER, fbo);
            GL33.glFramebufferTexture2D(GL33.GL_FRAMEBUFFER, GL33.GL_COLOR_ATTACHMENT0, GL33.GL_TEXTURE_2D, texture, 0);
            GL33.glViewport(0, 0, WIDTH, HEIGHT);
            GL33.glUseProgram(program);
            GL33.glBindVertexArray(vao);
            if (seamOnly) {
                String report = seamContinuity(ubo);
                Files.writeString(out.resolve("seam-continuity.txt"), report);
                System.out.print(report);
                return;
            }
            StringBuilder report = new StringBuilder();
            if (layers) verifyLayerTransparency(ubo);
            for (Shot shot : shots) {
                upload(ubo, shot);
                GL33.glBindBufferBase(GL33.GL_UNIFORM_BUFFER, 0, ubo);
                SkyStyle style = SkyStyle.values()[shot.style];
                boolean cached = layers && style.usesSkyLayer(shot.coverage);
                ByteBuffer reference = null;
                String define = "#define SKY_STYLE " + shot.style;
                int direct = layers ? program(define) : program;
                GL33.glUseProgram(direct);
                PreviewLayer layer = cached ? new PreviewLayer(define) : null;
                if (cached) {
                    GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
                    reference = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
                    GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, reference);
                    layer.draw(fbo, 0, HEIGHT);
                }
                for (int i = 0; i < 6; i++) GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
                GL33.glFinish();
                long start = System.nanoTime();
                for (int i = 0; i < 20; i++) {
                    if (cached) layer.draw(fbo, (i % 4) * HEIGHT / 4, HEIGHT / 4);
                    GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
                }
                GL33.glFinish();
                double ms = (System.nanoTime() - start) / 20e6;
                ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
                GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, pixels);
                ByteBuffer flipped = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
                for (int y = HEIGHT - 1; y >= 0; y--) {
                    pixels.limit((y + 1) * WIDTH * 4).position(y * WIDTH * 4);
                    flipped.put(pixels);
                }
                flipped.flip();
                STBImageWrite.stbi_write_png(out.resolve(shot.name + ".png").toString(), WIDTH, HEIGHT, 4, flipped, WIDTH * 4);
                report.append(String.format(Locale.ROOT, "%-24s %6.2f ms at %dx%d%n", shot.name, ms, WIDTH, HEIGHT));
                if (cached) {
                    long delta = 0;
                    pixels.clear();
                    for (int i = 0; i < WIDTH * HEIGHT * 4; i += 4)
                        for (int c = 0; c < 3; c++)
                            delta += Math.abs(Byte.toUnsignedInt(reference.get(i+c)) - Byte.toUnsignedInt(pixels.get(i+c)));
                    double mean = delta / (double)(WIDTH * HEIGHT * 3);
                    report.append(String.format(Locale.ROOT, "    cache/direct mean channel difference %.3f / 255%n", mean));
                    if (mean > 3.0) throw new AssertionError(shot.name + " sky layer differs from direct render by " + mean);
                    layer.close();
                }
                if (layers) GL33.glDeleteProgram(direct);
            }
            GL33.glUseProgram(program);
            // Temporal stability: real sky rotation (0.3 deg/s at 60 FPS) and a slow camera pan.
            Shot clear = new Shot("flicker", 0, night, 25, 30, 3, 128, 0f, 70);
            report.append(flicker(ubo, "sky rotation", clear, (float) Math.toRadians(0.005), 0f));
            report.append(flicker(ubo, "camera pan", clear, 0f, 0.15f));
            Files.writeString(out.resolve("timings.txt"), report);
            System.out.print(report);
            System.out.println("GPU: " + GL33.glGetString(GL33.GL_RENDERER));
        } finally {
            SDLVideo.SDL_GL_DestroyContext(context);
            SDLVideo.SDL_DestroyWindow(window);
            SDLInit.SDL_Quit();
        }
    }

    /** Gaps in the premultiplied painted layer must contribute zero light. */
    private static void verifyLayerTransparency(int ubo) throws Exception {
        String fragment = Files.readString(SHADERS.resolve("premium_sky.fsh")).replace("void main()", "void skyMain()") + """
                void main() {
                    // Azure and Afterglow both cache painted billows. Keep the volumetric layer off.
                    int style=screenPosition.x<0.0 ? 12 : 13;
                    gCoverage=0.0;
                    gStorm=0.0;
                    vec3 sun=vec3(0.0,1.0,0.0);
                    float yaw=screenPosition.x*2.0*PI, y=0.05+0.65*(screenPosition.y*0.5+0.5);
                    vec3 ray=vec3(vec2(cos(yaw),sin(yaw))*sqrt(1.0-y*y),y).xzy;
                    vec4 layer=pictureLayer(style,pictureScene(style),ray,sun,-sun,0.001,8.0,1.0,0.0);
                    bool gap=layer.a==0.0;
                    bool leak=gap && any(notEqual(layer.rgb,vec3(0.0)));
                    fragColor=vec4(leak?1.0:0.0,gap?1.0:0.0,layer.a>0.05?1.0:0.0,1.0);
                }
                """;
        int program = linkProgram(fragment);
        upload(ubo, new Shot("layer", 12, 0.35f, 0, 30, 1, 48, 0.5f, 70));
        GL33.glBindBufferBase(GL33.GL_UNIFORM_BUFFER, 0, ubo);
        GL33.glUseProgram(program);
        GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, pixels);
        GL33.glDeleteProgram(program);
        for (int side = 0; side < 2; side++) {
            int gaps = 0, clouds = 0;
            for (int y = 0; y < HEIGHT; y++) for (int x = side * WIDTH / 2; x < (side + 1) * WIDTH / 2; x++) {
                int i = (y * WIDTH + x) * 4;
                if (pixels.get(i) != 0) throw new AssertionError("Clear painted cloud gap emitted light");
                if (pixels.get(i+1) != 0) gaps++;
                if (pixels.get(i+2) != 0) clouds++;
            }
            if (gaps == 0 || clouds == 0) throw new AssertionError("Painted layer probe missed its clear or cloudy control");
        }
    }

    /**
     * Render paired rays approaching all twelve former cube edges from opposite sides.
     * Each pair differs by only 0.0001 degrees, so unrelated face fields or a UV-derivative
     * jump are defects. The ordinary-view control also requires a populated star field;
     * turning stars off cannot make this regression pass. Uses the production star code.
     */
    private static String seamContinuity(int ubo) {
        upload(ubo, new Shot("seams", 0, (float) Math.PI, 0, 30, 3, 128, 0, 70));
        GL33.glBindBufferBase(GL33.GL_UNIFORM_BUFFER, 0, ubo);
        FloatBuffer pixels = BufferUtils.createFloatBuffer(WIDTH * HEIGHT * 4);
        GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
        GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_FLOAT, pixels);
        double difference = 0, light = 0;
        int pairs = WIDTH / 2 * HEIGHT;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x += 2) {
                int left = (y * WIDTH + x) * 4;
                for (int channel = 0; channel < 3; channel++) {
                    float a = pixels.get(left + channel), b = pixels.get(left + 4 + channel);
                    if (!Float.isFinite(a) || !Float.isFinite(b)) throw new AssertionError("Non-finite sky edge sample");
                    difference += Math.abs(a - b);
                    light += a + b;
                }
            }
        }
        // This vec4's w is reserved by the seam wrapper for its ordinary-view control.
        GL33.glBindBuffer(GL33.GL_UNIFORM_BUFFER, ubo);
        GL33.glBufferSubData(GL33.GL_UNIFORM_BUFFER, (16 + 2 * 4 + 3) * Float.BYTES, new float[] {1});
        GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
        pixels.clear();
        GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_FLOAT, pixels);
        int starPixels = 0;
        for (int pixel = 0; pixel < WIDTH * HEIGHT; pixel++) {
            float brightness = Math.max(pixels.get(pixel * 4), Math.max(pixels.get(pixel * 4 + 1), pixels.get(pixel * 4 + 2)));
            if (!Float.isFinite(brightness)) throw new AssertionError("Non-finite ordinary sky sample");
            if (brightness > 0.05f) starPixels++;
        }
        // A separate full dust-lane probe crosses atan's longitude wrap opposite the core.
        GL33.glBufferSubData(GL33.GL_UNIFORM_BUFFER, (16 + 2 * 4 + 3) * Float.BYTES, new float[] {2});
        GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
        pixels.clear();
        GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_FLOAT, pixels);
        double dustDifference = 0, dustLight = 0;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x += 2) {
                int left = (y * WIDTH + x) * 4;
                for (int channel = 0; channel < 3; channel++) {
                    float a = pixels.get(left + channel), b = pixels.get(left + 4 + channel);
                    if (!Float.isFinite(a) || !Float.isFinite(b)) throw new AssertionError("Non-finite Milky Way wrap sample");
                    dustDifference += Math.abs(a - b);
                    dustLight += a + b;
                }
            }
        }
        double dustRelativeJump = dustDifference / Math.max(dustLight * 0.5, 1e-12);
        double meanDifference = difference / (pairs * 3);
        String report = String.format(Locale.ROOT,
                "12 sky edges, %,d paired rays: mean RGB jump %.8f; edge light %.8f; ordinary-view star pixels %,d%n"
                        + "Milky Way longitude wrap: relative dust-lane jump %.8f%nGPU: %s%n",
                pairs, meanDifference, light / (pairs * 6), starPixels, dustRelativeJump, GL33.glGetString(GL33.GL_RENDERER));
        if (starPixels < 100) throw new AssertionError("Star field disappeared; " + report);
        if (meanDifference > 0.005) throw new AssertionError("Directional sky seam; " + report);
        if (dustLight < 0.001 || dustRelativeJump > 0.0005) throw new AssertionError("Milky Way dust seam; " + report);
        return report;
    }

    private static int seamProgram(Path fragment) throws Exception {
        String source = Files.readString(fragment).replace("void main()", "void skyMain()") + """

                // Every adjacent pair crosses one former major-axis boundary. The remaining
                // component sweeps along that edge, with sub-row offsets covering many cells.
                void main() {
                    int px=int(gl_FragCoord.x), edge=(px/2)%12;
                    float t=((gl_FragCoord.y+float(px/24)/54.0)/720.0)*1.98-0.99;
                    float side=(px%2==0?-1.0:1.0)*0.000001;
                    float a=(edge%4<2?1.0:-1.0)*(1.0+side);
                    float b=(edge%2==0?1.0:-1.0)*(1.0-side);
                    vec3 ray=edge/4==0?vec3(a,b,t):edge/4==1?vec3(a,t,b):vec3(t,a,b);
                    if (Screen.w>1.5) {
                        ray=normalize(-GALACTIC_CENTER+cross(GALACTIC_POLE,GALACTIC_CENTER)*side+GALACTIC_POLE*t*0.33);
                        float band;
                        fragColor=vec4(milkyWay(ray,0.0005,band),1.0);
                        return;
                    } else if (Screen.w>0.5) {
                        vec2 uv=screenPosition*vec2(1.4,0.8);
                        ray=vec3(uv.x,uv.y+0.8,1.0);
                    }
                    ray=normalize(ray);
                    fragColor=vec4(stars(ray,ray,120.0,0.5,starFootprint(ray)),1.0);
                }
                """;
        // --seams also accepts a reference fragment from before star footprints were shared.
        if (!source.contains("mat3x2 starFootprint(")) source = source.replace(",starFootprint(ray)", "");
        return linkProgram(source);
    }

    /**
     * Mean frame-to-frame change of starlight in 16x16 pixel blocks, relative to the blocks' brightness.
     * Stars that keep their energy while crossing pixels score low; aliased, blinking stars score high.
     */
    private static String flicker(int ubo, String label, Shot shot, float starStep, float yawStep) {
        int frames = 60, blocksX = WIDTH / 16, blocksY = HEIGHT / 16;
        double[] previous = null;
        double change = 0, light = 0;
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        for (int frame = 0; frame < frames; frame++) {
            upload(ubo, shot.yawed(frame * yawStep), frame * starStep);
            GL33.glBindBufferBase(GL33.GL_UNIFORM_BUFFER, 0, ubo);
            GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
            pixels.clear();
            GL33.glReadPixels(0, 0, WIDTH, HEIGHT, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, pixels);
            // Starlight per block: block sum above the block's darkest pixel (the sky background).
            double[] blocks = new double[blocksX * blocksY];
            int[] floor = new int[blocksX * blocksY];
            java.util.Arrays.fill(floor, Integer.MAX_VALUE);
            for (int pass = 0; pass < 2; pass++)
                for (int y = 0; y < blocksY * 16; y++)
                    for (int x = 0; x < blocksX * 16; x++) {
                        int i = (y * WIDTH + x) * 4, b = (y / 16) * blocksX + x / 16;
                        int value = (pixels.get(i) & 255) + (pixels.get(i + 1) & 255) + (pixels.get(i + 2) & 255);
                        if (pass == 0) floor[b] = Math.min(floor[b], value);
                        else blocks[b] += value - floor[b];
                    }
            if (previous != null)
                for (int b = 0; b < blocks.length; b++) { change += Math.abs(blocks[b] - previous[b]); light += blocks[b]; }
            previous = blocks;
        }
        return String.format(Locale.ROOT, "flicker (%s): %.4f mean relative block change per frame%n", label, change / Math.max(1, light));
    }

    /** The baked cloud noise on its own texture unit, repeating; every program's SkyNoise sampler is pointed at it. */
    private static void bindNoise() throws Exception {
        var image = javax.imageio.ImageIO.read(Path.of("src/main/resources/assets/fellesvisuals/textures/sky/noise.png").toFile());
        int width = image.getWidth(), height = image.getHeight();
        ByteBuffer data = BufferUtils.createByteBuffer(width * height * 4);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int argb = image.getRGB(x, y);
            data.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
        }
        data.flip();
        GL33.glActiveTexture(GL33.GL_TEXTURE0 + NOISE_UNIT);
        GL33.glBindTexture(GL33.GL_TEXTURE_2D, GL33.glGenTextures());
        GL33.glTexImage2D(GL33.GL_TEXTURE_2D, 0, GL33.GL_RGBA8, width, height, 0, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, data);
        GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MIN_FILTER, GL33.GL_LINEAR);
        GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MAG_FILTER, GL33.GL_LINEAR);
        GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_S, GL33.GL_REPEAT);
        GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_T, GL33.GL_REPEAT);
        GL33.glActiveTexture(GL33.GL_TEXTURE0);
    }

    private static final int NOISE_UNIT = 5, ART_UNIT = 6;
    private static int artTexture;
    private static String loadedArt;

    private static void bindArt(SkyArt art) {
        if (art.path.equals(loadedArt)) return;
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            var w = stack.mallocInt(1);
            var h = stack.mallocInt(1);
            String file = Path.of("src/main/resources/assets/fellesvisuals", art.path).toString();
            var pixels = org.lwjgl.stb.STBImage.stbi_load(file, w, h, stack.mallocInt(1), 4);
            if (pixels == null) throw new IllegalStateException("Missing sky texture " + file);
            GL33.glActiveTexture(GL33.GL_TEXTURE0 + ART_UNIT);
            if (artTexture == 0) artTexture = GL33.glGenTextures();
            GL33.glBindTexture(GL33.GL_TEXTURE_2D, artTexture);
            GL33.glTexImage2D(GL33.GL_TEXTURE_2D, 0, GL33.GL_RGBA8, w.get(0), h.get(0), 0, GL33.GL_RGBA, GL33.GL_UNSIGNED_BYTE, pixels);
            org.lwjgl.stb.STBImage.stbi_image_free(pixels);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MAX_LEVEL, 4);
            GL33.glGenerateMipmap(GL33.GL_TEXTURE_2D);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MIN_FILTER, GL33.GL_LINEAR_MIPMAP_LINEAR);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MAG_FILTER, GL33.GL_LINEAR);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_S, GL33.GL_CLAMP_TO_EDGE);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_T, GL33.GL_CLAMP_TO_EDGE);
            GL33.glActiveTexture(GL33.GL_TEXTURE0);
            loadedArt = art.path;
        }
    }

    private static SkyPalette preset(Shot shot) {
        SkyStyle style = SkyStyle.values()[shot.style];
        for (SkyPalette p : SkyPalette.of(style))
            if (shot.name.replaceFirst("(-(ringed|noeye|ref|yaw[0-9]+|top|below|bottom|0x))+$", "").equals("fx-" + p.name().toLowerCase(Locale.ROOT))) return p;
        return SkyPalette.chosen(style, null);
    }

    private static void upload(int ubo, Shot shot) { upload(ubo, shot, 0f); }

    private static void upload(int ubo, Shot shot, float starOffset) {
        float yaw = (float) Math.toRadians(shot.yaw), pitch = (float) Math.toRadians(shot.pitch);
        float dx = (float) (-Math.sin(yaw) * Math.cos(pitch)), dy = (float) Math.sin(pitch), dz = (float) (Math.cos(yaw) * Math.cos(pitch));
        Matrix4f inverse = new Matrix4f().perspective((float) Math.toRadians(shot.fov), WIDTH / (float) HEIGHT, 0.05f, 1000f)
                .lookAt(0, 0, 0, dx, dy, dz, 0, 1, 0).invert();
        boolean night = Math.cos(shot.sunAngle) < -0.1;
        boolean dusk = !night && Math.cos(shot.sunAngle) < 0.25;
        float[] fog = night ? new float[] {0.012f, 0.016f, 0.03f} : dusk ? new float[] {0.72f, 0.52f, 0.42f} : new float[] {0.68f, 0.8f, 0.98f};
        // Fixed skies give world fog their own horizon colour (PremiumSkyRenderer.applyAlwaysNightFog).
        float[] styleFog = SkyStyle.values()[shot.style].painted() ? SkyStyle.values()[shot.style].fogColor((float) Math.cos(shot.sunAngle)) : SkyStyle.values()[shot.style].fogColor();
        SkyPalette preset0 = preset(shot);
        if (preset0 != null && preset0.repaints()) styleFog = preset0.horizonColor();
        if (styleFog != null) fog = styleFog;
        // Rain shots use the mist colour WeatherController gives the world fog.
        if (shot.rain > 0) fog = night ? new float[] {0.034f, 0.064f, 0.145f} : new float[] {0.40f, 0.47f, 0.58f};
        String[] palettes = {"green", "violet", "teal", "rose", "arctic"};
        float palette = 0;
        for (int i = 0; i < palettes.length; i++) if (shot.name.endsWith(palettes[i])) palette = i;
        float[] tint = {0f, 1f};
        int tintAt = shot.name.indexOf("-tint-");
        if (tintAt >= 0) {
            SkyTint preset = SkyTint.valueOf(shot.name.substring(tintAt + 6).toUpperCase(Locale.ROOT));
            float base = shot.style == 4 ? SkySettings.NEBULA_BASE_HUE : SkySettings.CAUSTICS_BASE_HUE;
            tint = SkyTint.shaderTint(preset.hueFor(base), preset.saturation, base);
        }
        if (shot.style == 4 && !legacy) fog = SkyArt.nebulaFog(SkySettings.NEBULA_BASE_HUE + 360f * tint[0], tint[1]);
        FloatBuffer data = BufferUtils.createFloatBuffer(SKY_FLOATS);
        float boltTop = 0.2f, boltAzimuth = (float) Math.toRadians(shot.boltAzimuth);
        inverse.get(0, data);
        data.position(16);
        data.put(new float[] {
                shot.name.contains("meteor-") ? 120f + Integer.parseInt(shot.name.substring(shot.name.lastIndexOf('-') + 1)) * 0.45f : Float.parseFloat(System.getenv().getOrDefault("SKY_SECONDS", "120")), shot.sunAngle, shot.rain, shot.style,
                1f, SkyStyle.values()[shot.style].hasClouds() ? shot.coverage : 0f, shot.detail, shot.steps,
                // The recolourable skies are shown at 1x sampling, as the game draws them; at 0x they leave out layers.
                WIDTH, HEIGHT, night ? 0.5f : 0f, shot.name.startsWith("fx-") && !shot.name.endsWith("-0x") ? 1f : 0f,
                0.47f, 0.65f, 1f, palette,
                shot.sunAngle + (float) Math.PI, 0f, shot.sunAngle + starOffset, 1f,
                fog[0], fog[1], fog[2], tint[1],
                shot.rain, shot.flash > 0 ? 1f : 0f, 417f, tint[0],
                (float) (Math.cos(boltAzimuth) * Math.cos(boltTop)), (float) Math.sin(boltTop),
                (float) (Math.sin(boltAzimuth) * Math.cos(boltTop)), shot.flash,
                shot.name.contains("mistsky") ? 1f : 0.35f, 0f, 0f, 0f,
                0f, 0f, 0f, 0f,
                1f, 1f, 1f, 0.15f,
                shot.name.contains("meteor") ? 60f : 0f, 0.25f, 0.5f, 0f,
                0f, 1f, 0f, 0f}); // Deck: dry weather, unit wind heading, no blizzard
        boolean eye = !shot.name.contains("-noeye");
        float[] colors = SkyPalette.uniforms(preset0, shot.name.contains("-ringed"), eye);
        var art = SkyArt.forSky(SkyStyle.values()[shot.style], preset0, eye);
        if (art != null && !legacy) {
            bindArt(art);
            art.apply(colors);
        }
        data.put(colors);
        if (data.hasRemaining()) throw new AssertionError("Incomplete SkyData upload");
        data.flip();
        GL33.glBindBuffer(GL33.GL_UNIFORM_BUFFER, ubo);
        GL33.glBufferData(GL33.GL_UNIFORM_BUFFER, data, GL33.GL_DYNAMIC_DRAW);
    }

    /** Exercises the production hemisphere writer and reader, with one quarter updated each frame at 60 FPS / 15 Hz. */
    private static final class PreviewLayer {
        final int writer, reader, texture, framebuffer;
        PreviewLayer(String define) throws Exception {
            String shader = Files.readString(SHADERS.resolve("premium_sky.fsh"));
            writer = linkProgram(shader.replace("#version 330", "#version 330\n#define CLOUD_CACHE_WRITE\n" + define));
            reader = program("#define CLOUD_CACHE_READ\n" + define);
            GL33.glUniformBlockBinding(writer, GL33.glGetUniformBlockIndex(writer, "SkyData"), 0);
            GL33.glUniformBlockBinding(reader, GL33.glGetUniformBlockIndex(reader, "SkyData"), 0);
            texture = GL33.glGenTextures();
            GL33.glBindTexture(GL33.GL_TEXTURE_2D, texture);
            GL33.glTexImage2D(GL33.GL_TEXTURE_2D, 0, GL33.GL_RGBA16F, HEIGHT, HEIGHT, 0, GL33.GL_RGBA, GL33.GL_FLOAT, (ByteBuffer)null);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MIN_FILTER, GL33.GL_LINEAR);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_MAG_FILTER, GL33.GL_LINEAR);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_S, GL33.GL_CLAMP_TO_EDGE);
            GL33.glTexParameteri(GL33.GL_TEXTURE_2D, GL33.GL_TEXTURE_WRAP_T, GL33.GL_CLAMP_TO_EDGE);
            framebuffer = GL33.glGenFramebuffers();
        }
        void close() {
            GL33.glDeleteProgram(writer);
            GL33.glDeleteProgram(reader);
            GL33.glDeleteTextures(texture);
            GL33.glDeleteFramebuffers(framebuffer);
        }
        void draw(int output, int row, int rows) {
            GL33.glBindFramebuffer(GL33.GL_FRAMEBUFFER, framebuffer);
            GL33.glFramebufferTexture2D(GL33.GL_FRAMEBUFFER, GL33.GL_COLOR_ATTACHMENT0, GL33.GL_TEXTURE_2D, texture, 0);
            GL33.glViewport(0, 0, HEIGHT, HEIGHT);
            GL33.glEnable(GL33.GL_SCISSOR_TEST);
            GL33.glScissor(0, row, HEIGHT, rows);
            GL33.glUseProgram(writer);
            GL33.glDrawArrays(GL33.GL_TRIANGLES, 0, 3);
            GL33.glDisable(GL33.GL_SCISSOR_TEST);
            GL33.glBindFramebuffer(GL33.GL_FRAMEBUFFER, output);
            GL33.glViewport(0, 0, WIDTH, HEIGHT);
            GL33.glUseProgram(reader);
        }
    }

    private static final boolean legacy = System.getenv("SKY_LEGACY") != null;

    private static int program(String defines) throws Exception {
        if (!legacy) defines += "\n#define SKY_ART";
        if (System.getenv("SKY_OPEN") != null) return linkProgram(Files.readString(SHADERS.resolve("premium_sky.fsh"))
                .replace("#version 330", "#version 330\n" + defines));
        String fragment = Files.readString(SHADERS.resolve("premium_sky.fsh")).replace("#version 330", "#version 330\n"+defines)
                .replace("void main()", "void skyMain()") + """

                // Preview only: rolling terrain silhouette below the horizon.
                void main() {
                    skyMain();
                    vec4 world=InverseViewProjection*vec4(screenPosition,1.0,1.0);
                    vec3 rd=normalize(world.xyz/world.w);
                    float azimuth=atan(rd.z,rd.x);
                    float ridge=-0.01+0.035*noise3(vec3(azimuth*5.0,0.0,1.3))+0.012*noise3(vec3(azimuth*23.0,4.0,2.0));
                    float ground=1.0-smoothstep(ridge-0.002,ridge+0.002,rd.y);
                    vec3 land=mix(vec3(0.010,0.012,0.016),vec3(0.20,0.27,0.16),smoothstep(-0.2,0.3,cos(Clock.y)));
                    fragColor.rgb=mix(fragColor.rgb,land,ground);
                }
                """;
        return linkProgram(fragment);
    }

    private static int linkProgram(String fragment) throws Exception {
        String vertex = Files.readString(SHADERS.resolve("premium_sky.vsh")).replace("gl_VertexIndex", "gl_VertexID");
        int program = GL33.glCreateProgram();
        GL33.glAttachShader(program, shader(GL33.GL_VERTEX_SHADER, vertex));
        GL33.glAttachShader(program, shader(GL33.GL_FRAGMENT_SHADER, fragment));
        GL33.glLinkProgram(program);
        if (GL33.glGetProgrami(program, GL33.GL_LINK_STATUS) == 0) throw new IllegalStateException(GL33.glGetProgramInfoLog(program));
        int art = GL33.glGetUniformLocation(program, "SkyArtwork");
        if (art >= 0) {
            GL33.glUseProgram(program);
            GL33.glUniform1i(art, ART_UNIT);
        }
        int noise = GL33.glGetUniformLocation(program, "SkyNoise");
        if (noise >= 0) {
            GL33.glUseProgram(program);
            GL33.glUniform1i(noise, NOISE_UNIT);
        }
        int block = GL33.glGetUniformBlockIndex(program, "SkyData");
        if (block != GL33.GL_INVALID_INDEX) {
            int bytes = GL33.glGetActiveUniformBlocki(program, block, GL33.GL_UNIFORM_BLOCK_DATA_SIZE);
            if (bytes > SKY_FLOATS * Float.BYTES) throw new AssertionError("SkyData requires " + bytes + " bytes");
        }
        return program;
    }

    private static int shader(int type, String source) {
        int shader = GL33.glCreateShader(type);
        GL33.glShaderSource(shader, source);
        GL33.glCompileShader(shader);
        if (GL33.glGetShaderi(shader, GL33.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(GL33.glGetShaderInfoLog(shader));
        return shader;
    }
}
