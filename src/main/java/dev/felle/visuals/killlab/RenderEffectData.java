package dev.felle.visuals.killlab;

import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;

/** Fabric creates the extra-data map on the first write, including a write of null.
 * These keys have no default value. Preserve transitions to null on a reused state.
 */
public final class RenderEffectData {
    private RenderEffectData() {}
    public static <T> void update(FabricRenderState state, RenderStateDataKey<T> key, T value) {
        if (value != null || state.getData(key) != null) state.setData(key, value);
    }
}
