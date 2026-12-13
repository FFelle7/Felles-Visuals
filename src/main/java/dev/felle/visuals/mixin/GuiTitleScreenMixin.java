package dev.felle.visuals.mixin;

import dev.felle.visuals.menu.FellesTitleScreen;
import dev.felle.visuals.menu.MenuSettings;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Wherever the game opens the vanilla title screen, the FellesVisuals one opens instead (unless switched off or on Lunar). */
@Mixin(Gui.class)
abstract class GuiTitleScreenMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen fellesvisuals$menu(Screen screen) {
        if (screen != null && screen.getClass() == TitleScreen.class && MenuSettings.active()) return new FellesTitleScreen();
        return screen;
    }
}
