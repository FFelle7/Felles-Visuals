package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.weather.PrecipitationBuilder;
import dev.felle.visuals.weather.PremiumWeatherPipelines;
import dev.felle.visuals.weather.WeatherController;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep Minecraft's snow texture and lighting. Drift and detailed rain can be enabled independently. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
    @Unique private static final Identifier VANILLA_RAIN = Identifier.withDefaultNamespace("textures/environment/rain.png");
    @Unique private static final Identifier PREMIUM_RAIN = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/environment/rain.png");

    @Unique private boolean fellesvisuals$cullBehind;
    @Unique private double fellesvisuals$camX, fellesvisuals$camZ;
    @Unique private float fellesvisuals$fwdX, fellesvisuals$fwdZ, fellesvisuals$pitch, fellesvisuals$behindCutoff;
    @Unique private int fellesvisuals$snowRadius, fellesvisuals$rainRadius;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void fellesvisuals$prepareExtractCull(
        ClientLevel level, float partialTick, Vec3 cameraPos, WeatherRenderState state, CallbackInfo ci
    ) {
        this.fellesvisuals$camX = cameraPos.x;
        this.fellesvisuals$camZ = cameraPos.z;
        dev.felle.visuals.weather.WeatherColumnCache.ensureContext(level, FellesVisualsClient.settings().weather.ordinal());
        this.fellesvisuals$cullBehind = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gameRenderer != null) {
            var cam = mc.gameRenderer.mainCamera();
            if (cam != null && Math.abs(cam.xRot()) < 55f) {
                float yawRad = (float) Math.toRadians(cam.yRot());
                this.fellesvisuals$fwdX = -Mth.sin(yawRad);
                this.fellesvisuals$fwdZ = Mth.cos(yawRad);
                this.fellesvisuals$pitch = cam.xRot();
                this.fellesvisuals$cullBehind = true;
            }
        }
    }

    @WrapOperation(
        method = "extractRenderState",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"
        )
    )
    private int fellesvisuals$cullAndCacheRainHeight(
        ClientLevel level, Heightmap.Types type, int x, int z, Operation<Integer> original
    ) {
        if (this.fellesvisuals$cullBehind) {
            float rx = (float) (x + 0.5 - this.fellesvisuals$camX);
            float rz = (float) (z + 0.5 - this.fellesvisuals$camZ);
            if (rx * this.fellesvisuals$fwdX + rz * this.fellesvisuals$fwdZ < this.fellesvisuals$behindCutoff) {
                // Returning Integer.MAX_VALUE makes topY == bottomY in vanilla's loop, cleanly skipping
                // getPrecipitationAt, getLightCoords, ColumnInstance allocation, and GPU vertex emission.
                return Integer.MAX_VALUE;
            }
        }
        int cached = dev.felle.visuals.weather.WeatherColumnCache.getHeightOrMiss(x, z);
        if (cached != Integer.MIN_VALUE) {
            return cached;
        }
        int h = original.call(level, type, x, z);
        dev.felle.visuals.weather.WeatherColumnCache.putHeight(x, z, h);
        return h;
    }

    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;renderWeather(Lcom/mojang/renderpearl/api/commands/RenderPass;Lnet/minecraft/client/renderer/texture/AbstractTexture;II)V", ordinal = 0))
    private void fellesvisuals$drawRain(WeatherEffectRenderer renderer, RenderPass pass, AbstractTexture texture,
                                        int start, int count, Operation<Void> draw, @Local(argsOnly = true) RenderPipeline vanilla) {
        if (count == 0) return;
        if (FellesVisualsClient.settings().premiumPrecipitation) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PremiumWeatherPipelines.replace(vanilla)));
            draw.call(renderer, pass, texture, start, count);
            pass.setPipeline(RenderSystem.getCompiledPipeline(vanilla));
        } else {
            draw.call(renderer, pass, texture, start, count);
        }
    }

    @ModifyArg(method = "prepare", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/texture/TextureManager;getTexture(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/AbstractTexture;"))
    private Identifier fellesvisuals$premiumPrecipitation(Identifier texture) {
        if (!FellesVisualsClient.settings().premiumPrecipitation) return texture;
        return VANILLA_RAIN.equals(texture) ? PREMIUM_RAIN : texture;
    }

    /** Scan both radii at biome borders. Snow must stay inside Minecraft's direction lookup table. */
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object fellesvisuals$rainDistance(Object vanilla) {
        var settings = FellesVisualsClient.settings();
        fellesvisuals$snowRadius = (Integer) vanilla;
        fellesvisuals$rainRadius = settings.premiumPrecipitation && !settings.weather.snowy()
                ? Math.round(settings.rainDistance) : fellesvisuals$snowRadius;
        int radius = Math.max(fellesvisuals$rainRadius, fellesvisuals$snowRadius);
        if (fellesvisuals$cullBehind) {
            float windForward = WeatherController.windX() * fellesvisuals$fwdX + WeatherController.windZ() * fellesvisuals$fwdZ;
            fellesvisuals$behindCutoff = PrecipitationBuilder.behindCutoff(radius, fellesvisuals$pitch, windForward, settings);
        }
        return radius;
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation fellesvisuals$withinRadius(ClientLevel level, BlockPos pos, Operation<Biome.Precipitation> original) {
        Biome.Precipitation type = original.call(level, pos);
        int radius = type == Biome.Precipitation.SNOW ? fellesvisuals$snowRadius : fellesvisuals$rainRadius;
        if (Math.abs(pos.getX() - Mth.floor(fellesvisuals$camX)) > radius
                || Math.abs(pos.getZ() - Mth.floor(fellesvisuals$camZ)) > radius) return Biome.Precipitation.NONE;
        // Match the zero-alpha boundary in PrecipitationBuilder before lighting and allocation.
        var settings = FellesVisualsClient.settings();
        if ((type == Biome.Precipitation.RAIN && settings.premiumPrecipitation)
                || (type == Biome.Precipitation.SNOW && settings.snowDrift > 0f)) {
            double dx = pos.getX() + 0.5 - fellesvisuals$camX, dz = pos.getZ() + 0.5 - fellesvisuals$camZ;
            double edge = radius + (type == Biome.Precipitation.RAIN ? 0.5 : 1.0);
            double distance2 = dx * dx + dz * dz;
            if (distance2 >= edge * edge) return Biome.Precipitation.NONE;
            if (type == Biome.Precipitation.RAIN && (distance2 <= settings.rainClearRadius * settings.rainClearRadius
                    || !PrecipitationBuilder.rainVisible(pos.getX(), pos.getZ(), settings.rainAmount)))
                return Biome.Precipitation.NONE;
        }
        return type;
    }

    @ModifyArg(method = "prepare", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;prepareInstances(Lcom/mojang/blaze3d/vertex/VertexConsumer;Ljava/util/List;Lnet/minecraft/world/phys/Vec3;FIF)V", ordinal = 1), index = 4)
    private int fellesvisuals$vanillaSnowFalloff(int radius) { return fellesvisuals$snowRadius; }

    @Inject(method = "prepareInstances", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$premiumColumns(VertexConsumer builder, List<WeatherEffectRenderer.ColumnInstance> columns, Vec3 cameraPos,
                                              float maxAlpha, int radius, float intensity, CallbackInfo ci) {
        var settings = FellesVisualsClient.settings();
        // Vanilla passes 1.0 for rain and 0.8 for snow.
        if (maxAlpha < 0.9f) {
            if (settings.snowDrift > 0f) {
                PrecipitationBuilder.snow(builder, columns, cameraPos, radius, intensity, settings.snowDrift);
                ci.cancel();
            }
            return;
        }
        if (!settings.premiumPrecipitation) return;
        PrecipitationBuilder.build(builder, columns, cameraPos, fellesvisuals$rainRadius, intensity, settings);
        ci.cancel();
    }

    @ModifyExpressionValue(method = "prepareInstances", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F"))
    private float fellesvisuals$snowOpacity(float vanilla, VertexConsumer builder, List<WeatherEffectRenderer.ColumnInstance> columns,
                                            Vec3 cameraPos, float maxAlpha, int radius, float intensity,
                                            @Local WeatherEffectRenderer.ColumnInstance column) {
        if (maxAlpha >= 0.9f) return vanilla;
        float snow = WeatherController.snowfall();
        if (snow <= 0f) return vanilla;
        // Close flakes cover many pixels. Ease them in over the first few blocks and let distant haze carry a whiteout.
        double dx = column.x() + 0.5 - cameraPos.x, dz = column.z() + 0.5 - cameraPos.z;
        float near = Math.clamp((float) (dx * dx + dz * dz - 0.25) / 8f, 0f, 1f);
        float opacity = (0.25f + 0.75f * near) * (0.54f - 0.19f * WeatherController.blizzard());
        return vanilla * (1f + (opacity - 1f) * snow);
    }
}
