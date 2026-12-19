package dev.felle.visuals.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import java.util.Optional;

/** Premultiplied cloud light and aurora across the upper hemisphere, shared by the sky and its reflections. */
final class CloudCache {
    private final GpuTexture[] textures = new GpuTexture[2];
    private final GpuTextureView[] views = new GpuTextureView[2];
    private int size, front, rows;
    private long started;
    private PremiumSkyRenderer.SkyData snapshot;

    boolean ready() { return snapshot != null; }
    GpuTextureView view() { return views[front]; }

    void update(CommandEncoder encoder, CompiledRenderPipeline pipeline,
                DynamicGpuDataStorage<PremiumSkyRenderer.SkyData> storage, PremiumSkyRenderer.SkyData data,
                int height, long now, float hertz) {
        // Higher tiers preserve finer cloud edges. Bound the refresh cost independently of 4K output and SSAA.
        int requested = Math.clamp(height, 384, 544 + 224 * (int)data.detail());
        int side = Math.min(requested, RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
        if (size != side) allocate(side);
        boolean refreshNow = snapshot == null || data.style() != snapshot.style() || data.steps() != snapshot.steps()
            || data.coverage() != snapshot.coverage() || data.auroraPalette() != snapshot.auroraPalette()
            || data.moonVisible() != snapshot.moonVisible() || !java.util.Arrays.equals(data.palette(), snapshot.palette()) || Math.abs(data.sunAngle() - snapshot.sunAngle()) > 0.08f
            || Math.abs(data.rain() - snapshot.rain()) > 0.15f;
        if (rows == 0 && !refreshNow && sameLighting(data, snapshot)) {
            // Keep the update clock current while the world, wind and animation are frozen.
            started = now;
            return;
        }
        if (refreshNow) rows = 0;
        // Distribute one refresh over its interval. All bands use one snapshot; swap only when complete.
        int end = refreshNow ? size : Math.min(size, (int)((now - started) * 1e-9 * hertz * size));
        if (end <= rows) return;
        if (rows == 0) snapshot = data;
        var buffer = storage.writeData(snapshot);
        var noise = PremiumSkyRenderer.noiseView();
        try (var pass = encoder.createRenderPass(() -> "FellesVisuals sky layer", views[1-front], Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.setUniform("SkyData", buffer);
            PremiumSkyRenderer.bindNoise(pass, noise);
            pass.enableScissor(0, rows, size, end - rows);
            pass.draw(3, 1, 0, 0);
        }
        rows = end;
        if (rows == size) {
            front = 1-front;
            rows = 0;
            started = now;
        }
    }

    private static boolean sameLighting(PremiumSkyRenderer.SkyData a, PremiumSkyRenderer.SkyData b) {
        return a.time() == b.time() && a.sunAngle() == b.sunAngle() && a.moonAngle() == b.moonAngle()
            && a.detail() == b.detail() && a.rain() == b.rain() && a.ambient().y == b.ambient().y
            && a.atmos().y == b.atmos().y && a.atmos().z == b.atmos().z && a.skyColor().equals(b.skyColor());
    }

    private void allocate(int side) {
        close();
        var device = RenderSystem.getDevice();
        for (int i = 0; i < textures.length; i++) {
            textures[i] = device.createTexture("FellesVisuals sky layer",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA16_FLOAT, side, side, 1, 1);
            views[i] = device.createTextureView(textures[i]);
        }
        size = side;
    }

    void close() {
        for (int i = 0; i < textures.length; i++) {
            if (views[i] != null) { views[i].close(); views[i] = null; }
            if (textures[i] != null) { textures[i].close(); textures[i] = null; }
        }
        size = rows = front = 0;
        snapshot = null;
    }
}
