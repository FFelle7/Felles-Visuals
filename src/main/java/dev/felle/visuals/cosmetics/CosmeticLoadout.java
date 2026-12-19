package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/**
 * A settings override carried on one render state, so a menu preview can wear a different cosmetic than the
 * player does. Layers read it with {@link #of}; states without it fall back to the player's settings.
 */
public final class CosmeticLoadout {
    public static final RenderStateDataKey<SkySettings> KEY = RenderStateDataKey.create(() -> "fellesvisuals:loadout");

    private static SkySettings previewing;

    private CosmeticLoadout() {}

    /** The loadout a preview is building its player with right now; the skin lookup reads it. Null outside previews. */
    public static SkySettings previewing() { return previewing; }

    public static void setPreviewing(SkySettings loadout) { previewing = loadout; }

    /** Viewer preferences apply to world players, never the wardrobe's sample models. */
    public static boolean hidden(AvatarRenderState state, CosmeticCategory slot) {
        if (state.id == OfflineAvatar.ID || of(state, null) != null) return false;
        SkySettings viewer = dev.felle.visuals.FellesVisualsClient.settings();
        return viewer.viewerHideAllCosmetics || switch (slot) {
            case CAPE -> viewer.viewerHideAllCapes || viewer.viewerHideOwnCape && OfflineAvatar.isYou(state);
            case WINGS -> viewer.viewerHideAllWings;
            case HEADBAND -> viewer.viewerHideAllHeadbands;
            case HAT -> viewer.viewerHideAllHats;
            case AURA -> viewer.viewerHideAllAuras;
            case SHIELD -> viewer.viewerHideAllShields;
            case BACK_WEAPON -> viewer.viewerHideAllBackWeapons;
        };
    }

    public static SkySettings of(AvatarRenderState state, SkySettings player) {
        SkySettings override = ((FabricRenderState) state).getData(KEY);
        if (override != null) return override;
        // Another player with this mod wears their own synced cosmetics (callers asking for previews only pass null).
        if (player != null) {
            SkySettings synced = dev.felle.visuals.cosmetics.sync.CosmeticSync.settings(state);
            if (synced != null) return synced;
        }
        return player;
    }
}
