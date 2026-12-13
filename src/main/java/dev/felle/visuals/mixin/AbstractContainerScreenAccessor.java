package dev.felle.visuals.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
    @Accessor("leftPos") int fellesvisuals$leftPos();
    @Accessor("topPos") int fellesvisuals$topPos();
    @Accessor("imageWidth") int fellesvisuals$imageWidth();
    @Accessor("imageHeight") int fellesvisuals$imageHeight();
}
