package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** The slots of the cosmetics tab. A hidden one is left out of the tab and is not worn, as if it did not exist. */
public enum CosmeticCategory {
    WINGS("Wings", s -> s.hideWings, (s, v) -> s.hideWings = v),
    HEADBAND("Headbands", s -> s.hideHeadbands, (s, v) -> s.hideHeadbands = v),
    HAT("Hats", s -> s.hideHats, (s, v) -> s.hideHats = v),
    AURA("Auras", s -> s.hideAuras, (s, v) -> s.hideAuras = v),
    CAPE("Capes", s -> s.hideCapes, (s, v) -> s.hideCapes = v),
    SHIELD("Back shields", s -> s.hideShields, (s, v) -> s.hideShields = v),
    BACK_WEAPON("Back weapons", s -> s.hideBackWeapons, (s, v) -> s.hideBackWeapons = v);

    public final String label;
    private final Predicate<SkySettings> hidden;
    private final BiConsumer<SkySettings, Boolean> setHidden;

    CosmeticCategory(String label, Predicate<SkySettings> hidden, BiConsumer<SkySettings, Boolean> setHidden) {
        this.label = label;
        this.hidden = hidden;
        this.setHidden = setHidden;
    }

    public boolean hidden(SkySettings settings) { return hidden.test(settings); }

    public void setHidden(SkySettings settings, boolean value) { setHidden.accept(settings, value); }
}
