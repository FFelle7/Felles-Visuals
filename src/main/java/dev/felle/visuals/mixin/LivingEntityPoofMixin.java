package dev.felle.visuals.mixin;

import dev.felle.visuals.killlab.KillLab;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Kill Lab presets can replace vanilla's grey death puff (client side only). */
@Mixin(LivingEntity.class)
abstract class LivingEntityPoofMixin {
    /** Every hit the server reports reaches here, whoever dealt it. */
    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void fellesvisuals$impact(net.minecraft.world.damagesource.DamageSource source, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.level().isClientSide()) return;
        dev.felle.visuals.killlab.HitImpacts.onDamage(self, source);
    }

    @Inject(method = "makePoofParticles", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hidePoof(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level().isClientSide() && KillLab.hidePoof(self)) ci.cancel();
    }
}
