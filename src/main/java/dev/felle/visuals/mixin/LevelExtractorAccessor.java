package dev.felle.visuals.mixin;

import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets dynamic lights mark nearby sections as urgent ("player changed"), so they are rebuilt right away. */
@Mixin(LevelExtractor.class)
public interface LevelExtractorAccessor {
    @Invoker("setSectionDirty")
    void fellesvisuals$setSectionDirty(int sectionX, int sectionY, int sectionZ, boolean playerChanged);
}
