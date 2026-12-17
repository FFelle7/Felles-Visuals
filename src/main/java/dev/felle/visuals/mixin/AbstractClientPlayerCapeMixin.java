package dev.felle.visuals.mixin;

import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
import dev.felle.visuals.cosmetics.sync.CosmeticSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Custom cape: your own player, and other players whose cosmetics are synced, in your own view. */
@Mixin(AbstractClientPlayer.class)
abstract class AbstractClientPlayerCapeMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$customCape(CallbackInfoReturnable<PlayerSkin> cir) {
        var self = Minecraft.getInstance().player;
        if (self == null) return;
        var player = (AbstractClientPlayer) (Object) this;
        if (!((Object) this == self || player.getUUID().equals(self.getUUID()))) {
            // A cape handed in by an integration (FClient's owner video capes) comes first.
            var handed = dev.felle.visuals.cosmetics.RemoteCapes.forPlayer(player.getUUID());
            if (handed != null) {
                cir.setReturnValue(CapeManager.applyWorn(cir.getReturnValue(), handed));
                return;
            }
            var synced = CosmeticSync.forPlayer(player);
            if (synced != null) cir.setReturnValue(CapeManager.applyWorn(cir.getReturnValue(), synced.settings()));
            return;
        }
        var preview = CosmeticLoadout.previewing();
        cir.setReturnValue(preview != null ? CapeManager.apply(cir.getReturnValue(), preview) : CapeManager.apply(cir.getReturnValue()));
    }
}
