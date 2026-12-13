package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Inventory styles. In glass, the vanilla container textures are skipped (a glass panel and slot cells stand in for
 * them), the recipe book's background becomes a glass panel where it was drawn, and inventory sprites (creative tabs
 * and scroller, recipe book tabs and slots) are drawn as glass. In the vanilla style the same textures are drawn,
 * tinted and faded.
 */
@Mixin(GuiGraphicsExtractor.class)
abstract class GuiGraphicsContainerTextureMixin {
    @WrapMethod(method = "blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V")
    private void fellesvisuals$containerTexture(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v,
            int width, int height, int srcWidth, int srcHeight, int textureWidth, int textureHeight, int color,
            Operation<Void> original) {
        if (GlassUi.inventoriesOn() && (GlassUi.isRecipeBookTexture(texture) || GlassUi.isContainerTexture(texture))) {
            if (GlassUi.glassInventories()) {
                if (GlassUi.isRecipeBookTexture(texture)) {
                    GlassUi.inventoryPanel((GuiGraphicsExtractor) (Object) this, x, y, width, height);
                }
                return;
            }
            color = GlassUi.containerColor(color);
        }
        original.call(pipeline, texture, x, y, u, v, width, height, srcWidth, srcHeight, textureWidth, textureHeight, color);
    }

    @WrapMethod(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V")
    private void fellesvisuals$inventorySprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
            int color, Operation<Void> original) {
        // Vanilla HUD panels deliberately reuse recipe_book/overlay_recipe.
        if (dev.felle.visuals.uilab.hud.HudRuntime.paintingWidget()) {
            original.call(pipeline, sprite, x, y, width, height, color);
            return;
        }
        if (GlassUi.inventorySprite((GuiGraphicsExtractor) (Object) this, sprite, x, y, width, height)) return;
        String path = sprite.getPath();
        if (path.startsWith("recipe_book/") || path.startsWith("container/creative_inventory/")) color = GlassUi.containerColor(color);
        original.call(pipeline, sprite, x, y, width, height, color);
    }
}
