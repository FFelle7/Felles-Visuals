package dev.felle.visuals.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;

/** Stable view: RenderSetup resolves this before the sky pass fills it for the same frame. */
final class ArenaSkyTexture extends AbstractTexture {
    final int width, height;

    ArenaSkyTexture(int width, int height) {
        this.width = width;
        this.height = height;
        var device = RenderSystem.getDevice();
        texture = device.createTexture("FellesVisuals reflected sky",
            GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
            GpuFormat.RGBA8_UNORM, width, height, 1, 1);
        try {
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR, FilterMode.LINEAR, false);
        } catch (RuntimeException error) {
            close();
            throw error;
        }
    }

    boolean ready() { return texture != null && textureView != null; }

    @Override public void close() {
        // The view refers to the texture, so release it first. Repeated close is harmless.
        if (textureView != null) { textureView.close(); textureView = null; }
        if (texture != null) { texture.close(); texture = null; }
    }
}
