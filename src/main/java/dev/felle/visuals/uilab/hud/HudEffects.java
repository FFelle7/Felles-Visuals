package dev.felle.visuals.uilab.hud;

import com.google.common.collect.Ordering;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Additions to Minecraft's own HUD and name tags: time left on effect icons, the drawn and coloured crosshair, target
 * brackets, hit markers, TNT timers and teammate markers. Each is off until chosen in the HUD editor.
 */
public final class HudEffects {
    private static final Map<MobEffect, Identifier> SPRITES = new IdentityHashMap<>();

    private HudEffects() {}

    static Identifier sprite(MobEffectInstance effect) {
        Holder<MobEffect> holder = effect.getEffect();
        return SPRITES.computeIfAbsent(holder.value(), key -> holder.unwrapKey()
                .map(id -> id.identifier().withPrefix("mob_effect/"))
                .orElse(Identifier.withDefaultNamespace("mob_effect/speed")));
    }

    /** Whether another mod already writes on the effect icons. */
    private static boolean othersTimeEffects() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("statuseffecttimer");
    }

    /** The time left under each vanilla effect icon, placed exactly where vanilla puts the icons. */
    public static void timers(GuiGraphicsExtractor g) {
        if (!HudRuntime.enabled()) return;
        HudProfile profile = HudRuntime.profile();
        if (!profile.effectTimers || HudRuntime.hidesVanillaEffects() || othersTimeEffects()) return;
        Minecraft client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || player.getActiveEffects().isEmpty()) return;
        var screen = client.gui.screen();
        if (screen != null && screen.showsActiveEffects()) return;
        Font font = client.font;
        int good = 0, bad = 0;
        for (MobEffectInstance effect : Ordering.natural().reverse().sortedCopy(player.getActiveEffects())) {
            if (!effect.showIcon()) continue;
            int x = g.guiWidth(), y = client.isDemo() ? 16 : 1;
            if (effect.getEffect().value().isBeneficial()) {
                x -= 25 * ++good;
            } else {
                x -= 25 * ++bad;
                y += 26;
            }
            String time = HudWidgetView.duration(effect);
            g.text(font, time, x + 12 - font.width(time) / 2, y + 16, 0xFFFFFFFF, true);
            if (effect.getAmplifier() > 0) {
                String level = HudWidgetView.roman(effect.getAmplifier() + 1);
                g.text(font, level, x + 22 - font.width(level), y + 3, 0xFFFFFFFF, true);
            }
        }
    }

    /** Other mods that draw their own crosshair; ours stands down for them. */
    public static String otherCrosshairMod() {
        var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
        for (String id : new String[] {"dynamiccrosshair", "betterdynamiccrosshair", "custom-crosshair-mod"}) {
            if (loader.isModLoaded(id)) return id;
        }
        return null;
    }

    private static boolean onTarget(Minecraft client) {
        return client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity living && living.isAlive();
    }

    private static int[][] shape = new int[0][];
    private static long shapeKey = -1;

    /** Draws the chosen crosshair where vanilla's sprite goes; false leaves vanilla's. */
    public static boolean shapedCrosshair(GuiGraphicsExtractor g) {
        if (!HudRuntime.enabled()) return false;
        HudProfile profile = HudRuntime.profile();
        if (profile.crosshairStyle == HudProfile.CrosshairStyle.VANILLA || otherCrosshairMod() != null) return false;
        long key = profile.crosshairStyle.ordinal() | (long) profile.crosshairSize << 8 | (long) profile.crosshairGap << 16
                | (long) profile.crosshairThickness << 24;
        if (key != shapeKey) {
            shape = HudCrosshair.shape(profile.crosshairStyle, profile.crosshairSize, profile.crosshairGap, profile.crosshairThickness);
            shapeKey = key;
        }
        Minecraft client = Minecraft.getInstance();
        int colour = profile.crosshairHighlight && onTarget(client) ? profile.crosshairColor : profile.crosshairShapeColor;
        // The centre pixel of vanilla's 15x15 sprite.
        int cx = (g.guiWidth() - 15) / 2 + 7, cy = (g.guiHeight() - 15) / 2 + 7;
        if (profile.crosshairOutline) {
            for (int[] r : shape) g.fill(cx + r[0] - 1, cy + r[1] - 1, cx + r[2] + 1, cy + r[3] + 1, 0xC0000000);
        }
        for (int[] r : shape) g.fill(cx + r[0], cy + r[1], cx + r[2], cy + r[3], 0xFF000000 | colour);
        return true;
    }

    private static final int[][] BRACKETS = HudCrosshair.brackets(9, 3);

    /** Drawn over the crosshair: the target colour on vanilla's, brackets on a target, and the hit marker. */
    public static void crosshair(GuiGraphicsExtractor g) {
        if (!HudRuntime.enabled()) return;
        HudProfile profile = HudRuntime.profile();
        if (!profile.crosshairHighlight && !profile.targetBrackets && !profile.hitMarkers) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !client.options.getCameraType().isFirstPerson()) return;
        int cx = (g.guiWidth() - 15) / 2 + 7, cy = (g.guiHeight() - 15) / 2 + 7;
        if (onTarget(client)) {
            int colour = 0xFF000000 | profile.crosshairColor;
            if (profile.crosshairHighlight && (profile.crosshairStyle == HudProfile.CrosshairStyle.VANILLA || otherCrosshairMod() != null)) {
                g.fill(cx - 4, cy, cx + 5, cy + 1, colour);
                g.fill(cx, cy - 4, cx + 1, cy + 5, colour);
            }
            if (profile.targetBrackets) {
                for (int[] r : BRACKETS) g.fill(cx + r[0], cy + r[1], cx + r[2], cy + r[3], colour);
            }
        }
        if (profile.hitMarkers) {
            int alpha = HudCrosshair.markerAlpha(System.currentTimeMillis() - HudData.INSTANCE.lastHitMillis());
            if (alpha == 0) return;
            // Outside a drawn ring, and with a shadow so a white marker still reads against a bright sky.
            int from = profile.crosshairStyle == HudProfile.CrosshairStyle.CIRCLE ? profile.crosshairSize * 3 / 4 + 2 : 4;
            diagonals(g, cx + 1, cy, from, (alpha * 3 / 4) << 24);
            diagonals(g, cx, cy, from, alpha << 24 | profile.hitMarkerColor);
        }
    }

    private static void diagonals(GuiGraphicsExtractor g, int cx, int cy, int from, int colour) {
        for (int i = from; i <= from + 4; i++) {
            g.fill(cx - i, cy - i, cx - i + 1, cy - i + 1, colour);
            g.fill(cx + i, cy - i, cx + i + 1, cy - i + 1, colour);
            g.fill(cx - i, cy + i, cx - i + 1, cy + i + 1, colour);
            g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, colour);
        }
    }

    /** Seconds left over primed TNT, shown as its name tag. */
    public static void tntTimer(PrimedTnt tnt, TntRenderState state) {
        if (!HudRuntime.enabled()) return;
        if (!HudRuntime.profile().tntTimers || Minecraft.getInstance().gui.hud.isHidden()) return;
        float seconds = Math.max(0, state.fuseRemainingInTicks / 20f);
        state.nameTag = Component.literal(String.format(java.util.Locale.ROOT, "%.1f", seconds))
                .withColor(seconds < 1 ? 0xFF5555 : seconds < 2 ? 0xFFAA00 : 0xFFFFFF);
        state.nameTagAttachment = new Vec3(0, tnt.getBbHeight(), 0);
    }

    /** A diamond in the team colour before a teammate's name. */
    public static void teamMarker(Avatar avatar, AvatarRenderState state) {
        if (!HudRuntime.enabled()) return;
        if (state.nameTag == null || !HudRuntime.profile().teamMarkers) return;
        var self = Minecraft.getInstance().player;
        if (self == null || avatar == self || self.getTeam() == null || !avatar.isAlliedTo(self)) return;
        state.nameTag = Component.literal("◆ ").withColor(avatar.getTeamColor() & 0xFFFFFF).append(state.nameTag);
    }
}
