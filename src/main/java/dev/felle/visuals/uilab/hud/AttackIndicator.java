package dev.felle.visuals.uilab.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;

/**
 * The attack indicator in place of Minecraft's crosshair one: Minecraft's sword and bar drawn smoothly and in colour,
 * a sleek bar, a ring round the crosshair, the crosshair itself filling up, or your own picture that is dim while
 * the attack recharges and full brightness once it is ready. It shows the same thing Minecraft's does; it only
 * draws it differently.
 */
public final class AttackIndicator {
    private static final Identifier FULL = Identifier.withDefaultNamespace("hud/crosshair_attack_indicator_full");
    private static final Identifier BACKGROUND = Identifier.withDefaultNamespace("hud/crosshair_attack_indicator_background");
    private static final Identifier PROGRESS = Identifier.withDefaultNamespace("hud/crosshair_attack_indicator_progress");

    /** The recharge as Minecraft sees it: 0..1, and whether the full "ready on a target" sword would show. */
    public record State(float charge, boolean readyOnTarget) {
        public boolean visible(HudProfile p) { return charge < 1f || readyOnTarget || p.attackIndicatorShowReady; }
    }

    private AttackIndicator() {}

    /** True when ours is drawn, so Minecraft's own crosshair indicator stays hidden. */
    public static boolean replacesVanilla() {
        return HudRuntime.enabled() && HudRuntime.profile().attackIndicator != HudProfile.AttackIndicatorStyle.VANILLA
                && HudEffects.otherCrosshairMod() == null;
    }

    /** The local player's recharge, or null when no indicator belongs on screen (third person, spectator, no player). */
    public static State state(Minecraft client) {
        var player = client.player;
        if (player == null || client.gameMode == null || !client.options.getCameraType().isFirstPerson()
                || client.gameMode.getPlayerMode() == GameType.SPECTATOR) return null;
        float charge = Math.clamp(player.getAttackStrengthScale(client.getDeltaTracker().getGameTimeDeltaPartialTick(false)), 0f, 1f);
        boolean ready = false;
        // Minecraft's own rule for the full sword.
        if (client.crosshairPickEntity instanceof LivingEntity target && charge >= 1f) {
            ready = player.getCurrentItemAttackStrengthDelay() > 5f && target.isAlive();
            var range = player.getActiveItem().get(DataComponents.ATTACK_RANGE);
            ready &= range == null || client.hitResult == null || range.isInRange(player, client.hitResult.getLocation());
        }
        return new State(charge, ready);
    }

    /** The crosshair's own charge-up look, when the "Crosshair fills" indicator is chosen. */
    public static CrosshairArt.Charge crosshairCharge(Minecraft client, HudProfile p) {
        if (p.attackIndicator != HudProfile.AttackIndicatorStyle.CROSSHAIR || !replacesVanilla()) return CrosshairArt.Charge.FULL;
        State state = state(client);
        if (state == null || state.charge() >= 1f) return CrosshairArt.Charge.FULL;
        return new CrosshairArt.Charge(p.attackIndicatorDim / 100f, state.charge());
    }

    /** Draws the chosen indicator below (or around) the crosshair. */
    public static void draw(GuiGraphicsExtractor g) {
        if (!replacesVanilla()) return;
        HudProfile p = HudRuntime.profile();
        if (p.attackIndicator == HudProfile.AttackIndicatorStyle.CROSSHAIR) return;
        Minecraft client = Minecraft.getInstance();
        State state = state(client);
        if (state == null || !state.visible(p)) return;
        draw(g, p, state, g.guiWidth() / 2f, g.guiHeight() / 2f, client.getWindow().getGuiScale());
    }

    /** Draws {@code state} for a crosshair centred at ({@code cx}, {@code cy}); also used by the settings preview. */
    public static void draw(GuiGraphicsExtractor g, HudProfile p, State state, float cx, float cy, double guiScale) {
        float scale = p.attackIndicatorScale / 100f, unit = (float) Math.max(1, guiScale);
        boolean ready = state.charge() >= 1f;
        int color = ready ? p.attackIndicatorReadyColor : p.attackIndicatorColor;
        g.pose().pushMatrix();
        // Every indicator is drawn in screen pixels, so the bar moves smoothly instead of in GUI-pixel steps.
        g.pose().translate(cx, cy);
        g.pose().scale(1f / unit, 1f / unit);
        float s = scale * unit, below = (p.attackIndicatorOffset + 7) * unit;
        try {
            switch (p.attackIndicator) {
                case CLASSIC -> classic(g, state, s, below, color);
                case BAR -> bar(g, state, s, below, color);
                case RING -> ring(g, state, s, color);
                case IMAGE -> image(g, p, state, s, below);
                default -> { }
            }
        } finally {
            g.pose().popMatrix();
        }
    }

    /** Minecraft's own sword and bar, in colour and with a smooth fill. */
    private static void classic(GuiGraphicsExtractor g, State state, float s, float below, int color) {
        int w = Math.round(16 * s), left = Math.round(-8 * s), top = Math.round(below - 7 * s);
        if (state.readyOnTarget()) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, FULL, left, top, w, w, 0xFF000000 | color);
            return;
        }
        int h = Math.round(4 * s);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, left, top, w, h, 0xFF000000 | CrosshairArt.scale(color, 0.55f));
        int filled = Math.round(17 / 16f * w * state.charge());
        if (filled > 0) g.blitSprite(RenderPipelines.GUI_TEXTURED, PROGRESS, w, h, 0, 0, left, top, Math.min(w, filled), h, 0xFF000000 | color);
    }

    /** A thin bar with rounded look: dark track, coloured fill, a soft glow once ready. */
    private static void bar(GuiGraphicsExtractor g, State state, float s, float below, int color) {
        int half = Math.round(10 * s), h = Math.max(2, Math.round(2 * s)), top = Math.round(below - 3 * s);
        g.fill(-half - 1, top - 1, half + 1, top + h + 1, 0x70000000);
        int end = -half + Math.round(2 * half * state.charge());
        g.fill(-half, top, end, top + h, 0xFF000000 | color);
        if (state.charge() >= 1f) g.fill(-half - 1, top - 2, half + 1, top - 1, 0x50000000 | color);
    }

    /** A ring round the crosshair that closes clockwise from the top as the attack recharges. */
    private static void ring(GuiGraphicsExtractor g, State state, float s, int color) {
        float radius = 11 * s, thickness = Math.max(1.5f, 1.4f * s);
        int segments = 64, lit = Math.round(segments * state.charge());
        float length = (float) (2 * Math.PI * radius / segments) + 1;
        for (int i = 0; i < segments; i++) {
            boolean on = i < lit;
            int c = on ? 0xFF000000 | color : 0x50000000;
            g.pose().pushMatrix();
            g.pose().rotate((float) (2 * Math.PI * (i + 0.5) / segments));
            g.fill(Math.round(-length / 2), Math.round(-radius - thickness), Math.round(length / 2), Math.round(-radius), c);
            g.pose().popMatrix();
        }
    }

    /** Your picture: dim while recharging (filling up from the bottom if chosen), full brightness when ready. */
    private static void image(GuiGraphicsExtractor g, HudProfile p, State state, float s, float below) {
        CrosshairImages.Loaded picture = CrosshairImages.get(p.attackIndicatorImage);
        if (picture == null) {
            classic(g, state, s, below, state.charge() >= 1f ? p.attackIndicatorReadyColor : p.attackIndicatorColor);
            return;
        }
        float size = 16 * s;
        CrosshairArt.Charge charge = state.charge() >= 1f ? CrosshairArt.Charge.FULL
                : new CrosshairArt.Charge(p.attackIndicatorDim / 100f, p.attackIndicatorFill ? state.charge() : 0f);
        CrosshairArt.picture(g, picture, size, 255, charge, 0, below + size / 2f - 7 * s);
    }
}
