package dev.felle.visuals.mixin;

import com.mojang.serialization.MapCodec;
import dev.felle.visuals.lighting.SculkGlow;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSources;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the block atlas file ask for {@link SculkGlow}. */
@Mixin(SpriteSources.class)
abstract class SpriteSourcesMixin {
    @Shadow @Final private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends SpriteSource>> ID_MAPPER;

    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void fellesvisuals$sculkGlow(CallbackInfo ci) { ID_MAPPER.put(SculkGlow.ID, SculkGlow.CODEC); }
}
