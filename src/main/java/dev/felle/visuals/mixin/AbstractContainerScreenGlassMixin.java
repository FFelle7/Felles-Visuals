package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Glass inventories: a cell under every slot, and the title labels in a colour that reads on dark glass. */
@Mixin(AbstractContainerScreen.class)
abstract class AbstractContainerScreenGlassMixin {
    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void fellesvisuals$slotCell(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        if (slot.isActive() && GlassUi.glassInventories()) GlassUi.slotCell(graphics, slot.x, slot.y);
    }

    @ModifyConstant(method = "extractLabels", constant = @Constant(intValue = -12566464))
    private int fellesvisuals$labelColour(int vanilla) {
        return GlassUi.labelColor(vanilla);
    }
}
