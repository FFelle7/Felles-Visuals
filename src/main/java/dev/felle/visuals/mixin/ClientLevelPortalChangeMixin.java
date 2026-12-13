package dev.felle.visuals.mixin;

import dev.felle.visuals.portal.PortalSurfaces;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A portal lit or broken anywhere near you is redrawn on the next tick, not at the next periodic scan. */
@Mixin(ClientLevel.class)
abstract class ClientLevelPortalChangeMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void fellesvisuals$portalChanged(BlockPos pos, BlockState old, BlockState current, int flags, CallbackInfo ci) {
        if (PortalSurfaces.isPortal(old) || PortalSurfaces.isPortal(current)) PortalSurfaces.rescanSoon();
    }
}
