package dev.felle.visuals.portal;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Portal looks: the settings, the shader pipelines (world surfaces and GUI) and the small texture that hands the
 * settings to portal_surface.fsh, one row per use. Client thread only.
 */
public final class Portals {
    static final int ROW_NETHER = 0, ROW_END = 1, ROW_PREVIEW = 2, ROW_OVERLAY = 3, ROW_CAPES = 4;
    /** Cape themes that wear a portal look, one per look, in the order of {@link PortalSettings.Look}. */
    public static final String CAPE_PREFIX = "PORTAL_";
    static final int MODE_SURFACE = 0, MODE_TUNNEL = 1, MODE_VEIL = 2;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("portals.json");
    private static final Identifier PARAMS = Identifier.fromNamespaceAndPath("fellesvisuals", "dynamic/portal_params");
    private static final RenderPipeline WORLD_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/portal_surface"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_surface"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_surface"))
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withColorTargetState(ColorTargetState.DEFAULT)
        .withDepthStencilState(DepthStencilState.DEFAULT)
        .withCull(false)
        .build();
    /** Opaque and depth-writing, so it hides the vanilla portal faces just behind it. */
    static final RenderType SURFACE = RenderType.create("fellesvisuals_portal_surface",
        RenderSetup.builder(WORLD_PIPELINE).withTexture("Sampler0", PARAMS).createRenderSetup());
    /** The cloth cape's own vertices through the portal shader. */
    private static final RenderPipeline CAPE_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/portal_cape"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_cape"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_surface"))
        .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
        .withVertexBinding(0, DefaultVertexFormat.ENTITY)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withColorTargetState(ColorTargetState.DEFAULT)
        .withDepthStencilState(DepthStencilState.DEFAULT)
        .withCull(false)
        .build();
    public static final RenderType CAPE = RenderType.create("fellesvisuals_portal_cape",
        RenderSetup.builder(CAPE_PIPELINE).withTexture("Sampler0", PARAMS).createRenderSetup());
    private static final RenderPipeline GUI_PIPELINE = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/portal_gui"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_gui"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/portal_surface"))
        .withShaderDefine("PORTAL_GUI")
        .build();

    private static PortalSettings settings;
    private static DynamicTexture params;

    public static void registerPipelines() {
        RenderPipelines.registerOptional(CAPE_PIPELINE);
        RenderPipelines.registerOptional(WORLD_PIPELINE);
        RenderPipelines.registerOptional(GUI_PIPELINE);
    }

    private Portals() {}

    public static PortalSettings settings() {
        if (settings == null) settings = PortalSettings.load(FILE);
        return settings;
    }

    public static void save() { settings().save(FILE); }

    // ------------------------------------------------------------------ parameter texture

    private static NativeImage pixels() {
        if (params == null) {
            params = new DynamicTexture(() -> "FellesVisuals portal parameters", 4, 8, true);
            Minecraft.getInstance().getTextureManager().register(PARAMS, params);
        }
        return params.getPixels();
    }

    /** Writes one row: the look of a Nether ({@code end} false) or End portal, a mode, and the GUI's view values. */
    private static void row(int row, boolean end, int mode, float yaw, float pitch, float aspect, float strength) {
        PortalSettings s = settings();
        NativeImage image = pixels();
        PortalSettings.Look look = end ? s.endLook : s.netherLook;
        image.setPixel(0, row, look.ordinal() << 24 | (end ? s.endColor : s.netherColor));
        image.setPixel(1, row, unit(s.speed / 4f) << 24 | (end ? s.endColor2 : s.netherColor2));
        image.setPixel(2, row, mode << 24 | unit(s.depth / 2f) << 16 | unit(s.glow / 2f) << 8 | unit(s.shimmer));
        image.setPixel(3, row, unit(strength) << 24 | unit(yaw / 180f + 0.5f) << 16 | unit(pitch / 180f + 0.5f) << 8 | unit(aspect / 4f));
    }

    private static int unit(float v) { return Math.round(Math.clamp(v, 0f, 1f) * 255f); }

    // ------------------------------------------------------------------ capes

    /** The look a portal cape theme wears, or null when the theme is not a portal one. */
    public static PortalSettings.Look capeLook(String theme) {
        if (theme == null || !theme.startsWith(CAPE_PREFIX)) return null;
        for (PortalSettings.Look look : PortalSettings.Look.values()) if (theme.equals(CAPE_PREFIX + look.name())) return look;
        return null;
    }

    /**
     * Fills the cape rows for this frame (one per look, all in the cape's chosen colour) and returns the row for
     * {@code look}. The deep colour is the chosen one, darkened and leaning toward violet.
     */
    public static int capeRow(PortalSettings.Look look, int color) {
        PortalSettings s = settings();
        NativeImage image = pixels();
        int r = color >>> 16 & 255, g = color >>> 8 & 255, b = color & 255;
        int deep = (r / 5 + 8) << 16 | (g / 6) << 8 | Math.min(255, b / 4 + 24);
        int row = ROW_CAPES + look.ordinal();
        image.setPixel(0, row, look.ordinal() << 24 | (color & 0xFFFFFF));
        image.setPixel(1, row, unit(s.speed / 4f) << 24 | deep);
        // A cape is narrow: a softer edge, so the glow frames it instead of washing over it.
        image.setPixel(2, row, MODE_SURFACE << 24 | unit(s.depth / 2f) << 16 | unit(s.glow * 0.3f / 2f) << 8 | unit(s.shimmer * 0.5f));
        image.setPixel(3, row, 0xFF808040);
        params.upload();
        return row;
    }

    /** Refreshes the world rows before portals are drawn. */
    static void prepareWorld() {
        row(ROW_NETHER, false, MODE_SURFACE, 0, 0, 1, 1);
        row(ROW_END, true, MODE_SURFACE, 0, 0, 1, 1);
        params.upload();
    }

    // ------------------------------------------------------------------ GUI

    /** The lab's preview: a portal window seen from {@code yaw}/{@code pitch} degrees. */
    public static void drawPreview(GuiGraphicsExtractor g, boolean end, int x, int y, int w, int h, float yaw, float pitch) {
        row(ROW_PREVIEW, end, MODE_SURFACE, Math.clamp(yaw, -90f, 90f), Math.clamp(pitch, -90f, 90f), w / (float) Math.max(1, h), 1);
        params.upload();
        draw(g, ROW_PREVIEW, x, y, w, h, 1f);
    }

    /** A travel overlay over the rectangle: the tunnel or veil at {@code strength} (0 clear .. 1 covered). */
    public static void drawOverlay(GuiGraphicsExtractor g, boolean end, boolean veil, int x, int y, int w, int h, float strength) {
        row(ROW_OVERLAY, end, veil ? MODE_VEIL : MODE_TUNNEL, 0, 0, w / (float) Math.max(1, h), strength);
        params.upload();
        draw(g, ROW_OVERLAY, x, y, w, h, 1f);
    }

    private static void draw(GuiGraphicsExtractor g, int row, int x, int y, int w, int h, float alpha) {
        int color = Math.round(Math.clamp(alpha, 0f, 1f) * 255f) << 24 | row;
        g.blit(GUI_PIPELINE, PARAMS, x, y, 0, 0, w, h, 4, 4, 4, 4, color);
    }
}
