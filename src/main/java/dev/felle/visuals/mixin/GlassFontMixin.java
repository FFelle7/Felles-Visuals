package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import dev.felle.visuals.ui.FellesHubScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FontDescription;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The interface's typeface: text in Minecraft's default font is drawn in the chosen one instead. */
@Mixin(Font.class)
abstract class GlassFontMixin {
    private static final FontDescription[] FELLES_HUB_FONTS = java.util.stream.IntStream.rangeClosed(1, 6)
            .mapToObj(scale -> new FontDescription.Resource(Identifier.parse("fellesvisuals:ui_inter_" + scale)))
            .toArray(FontDescription[]::new);

    @ModifyVariable(method = "getGlyphSource", at = @At("HEAD"), argsOnly = true)
    private FontDescription fellesvisuals$font(FontDescription font) {
        if (!FontDescription.DEFAULT.equals(font)) return font;
        FontDescription chosen = GlassUi.fontDescription();
        if (chosen != null) return chosen;
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.gui != null && client.gui.screen() instanceof FellesHubScreen
                && !GlassUi.settings().enabled) {
            int scale = Math.clamp(client.getWindow().getGuiScale(), 1, FELLES_HUB_FONTS.length);
            return FELLES_HUB_FONTS[scale - 1];
        }
        return font;
    }
}
