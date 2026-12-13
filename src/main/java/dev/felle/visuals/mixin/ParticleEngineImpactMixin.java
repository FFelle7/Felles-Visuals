package dev.felle.visuals.mixin;

import dev.felle.visuals.killlab.HitImpacts;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hit impacts can replace vanilla's hearts, crit stars and sweep marks. */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineImpactMixin {
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideHitParticle(ParticleOptions options, double x, double y, double z, double xa, double ya, double za, CallbackInfoReturnable<Particle> cir) {
        if (HitImpacts.hidesParticle(options)) cir.setReturnValue(null);
    }

    @Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideEmitter(Entity entity, ParticleOptions options, CallbackInfo ci) {
        if (HitImpacts.hidesParticle(options)) ci.cancel();
    }

    @Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideTimedEmitter(Entity entity, ParticleOptions options, int lifeTime, CallbackInfo ci) {
        if (HitImpacts.hidesParticle(options)) ci.cancel();
    }
}
