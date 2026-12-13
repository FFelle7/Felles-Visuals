package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** The creative inventory writes its own tab title; it follows the interface's label colour like other containers. */
@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeLabelMixin {
    @ModifyConstant(method = "extractLabels", constant = @Constant(intValue = -12566464))
    private int fellesvisuals$labelColour(int vanilla) {
        return GlassUi.labelColor(vanilla);
    }
}
