package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.hud.HudData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What the HUD widgets only learn from the server: confirmed hits, totem pops and how fast its ticks run. */
@Mixin(ClientPacketListener.class)
abstract class HudPacketMixin {
    /** The vanilla "totem of undying" entity event. */
    private static final byte TOTEM_EVENT = 35;

    // TAIL runs on the client thread: the network thread leaves each handler early to reschedule itself there.
    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void fellesvisuals$hits(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        HudData.INSTANCE.damaged(packet.entityId(), packet.sourceCauseId());
    }

    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void fellesvisuals$totems(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (packet.getEventId() != TOTEM_EVENT || level == null) return;
        Entity entity = packet.getEntity(level);
        if (entity != null) HudData.INSTANCE.totem(entity.getId());
    }

    @Inject(method = "handleSetTime", at = @At("TAIL"))
    private void fellesvisuals$tps(ClientboundSetTimePacket packet, CallbackInfo ci) {
        HudData.INSTANCE.serverTime(packet.gameTime());
    }
}
