package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * A stand-in of you for previews outside a world: your signed-in skin on a player model, wearing the mod's
 * cosmetics. It is only a render state (no entity, no level), tagged with {@link #ID} so the cosmetic layers
 * dress it as they would dress you.
 */
public final class OfflineAvatar {
    /** Never a real entity id: entity ids count up from 1. */
    public static final int ID = -1_000_007;
    private static Supplier<PlayerSkin> skin;

    private OfflineAvatar() {}

    /** A fresh state for this frame; {@code loadout} (nullable) replaces your saved cosmetics. */
    public static AvatarRenderState state(SkySettings loadout, float ageInTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (skin == null) skin = mc.getSkinManager().createLookup(mc.getGameProfile(), false);
        AvatarRenderState state = new AvatarRenderState();
        SkySettings previewing = CosmeticLoadout.previewing();
        CosmeticLoadout.setPreviewing(loadout);
        try {
            state.skin = loadout != null ? CapeManager.apply(skin.get(), loadout) : CapeManager.apply(skin.get());
        } finally {
            CosmeticLoadout.setPreviewing(previewing);
        }
        state.id = ID;
        state.ageInTicks = ageInTicks;
        state.boundingBoxWidth = 0.6f;
        state.boundingBoxHeight = 1.8f;
        state.eyeHeight = 1.62f;
        if (loadout != null) ((FabricRenderState) state).setData(CosmeticLoadout.KEY, loadout);
        return state;
    }

    /** True for you, the offline stand-in, and other players whose cosmetics are synced. */
    public static boolean wears(AvatarRenderState state) {
        return isYou(state) || dev.felle.visuals.cosmetics.sync.CosmeticSync.forState(state) != null;
    }

    /** True for your own player and for the offline stand-in. */
    public static boolean isYou(AvatarRenderState state) {
        if (state.id == ID) return true;
        var player = Minecraft.getInstance().player;
        return player != null && player.getId() == state.id;
    }
}
