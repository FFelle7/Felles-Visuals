package dev.felle.visuals;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.felle.visuals.ui.FellesHubScreen;

/** Opens the hub from Mod Menu's list. Loaded only when Mod Menu asks for it, so Mod Menu stays optional. */
public final class ModMenuEntry implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return FellesHubScreen::open;
    }
}
