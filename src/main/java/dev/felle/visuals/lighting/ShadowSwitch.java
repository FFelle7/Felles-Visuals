package dev.felle.visuals.lighting;

import dev.felle.visuals.SkySettings;
import dev.felle.visuals.nativeshader.NativeShaderProfile;

/**
 * The one switch for sun shadows, shown in FClient Shaders. Two saved settings stand behind it: shadows as part of a look,
 * and the older Better Shadows, which also work without one. Both files stay as they are, so nothing has to be converted
 * and an older version still reads them.
 */
public record ShadowSwitch(NativeShaderProfile look, SkySettings own) {
    public boolean on() { return look.enabled() && look.shadows || own.betterShadows; }

    /** Off means off, whichever of the two had switched them on. A look that is not running keeps its own choice. */
    public void set(boolean on) {
        if (look.enabled()) look.shadows = on;
        if (!on || !look.enabled()) own.betterShadows = on;
    }

    /** The quality that is drawn right now. */
    public ShadowQuality quality() { return look.enabled() && look.shadows ? look.shadowQuality : own.shadowQuality; }

    public void quality(ShadowQuality quality) { look.shadowQuality = own.shadowQuality = quality; }
}
