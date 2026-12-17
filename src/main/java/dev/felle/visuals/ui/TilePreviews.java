package dev.felle.visuals.ui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The cosmetics library's tile pictures. Drawing a player with wings, a headband and a cloth cape costs a
 * millisecond or two, and a full page shows dozens of them: redrawing every tile every frame is what made the page
 * slow to open and to scroll. So each tile keeps its own picture, and only a few are redrawn per frame, the ones
 * that have waited longest first; the rest show the picture they already have, which still moves with the scroll.
 * A new page of tiles therefore fills in over a few frames instead of stalling one.
 */
public final class TilePreviews {
    /** A tile is redrawn at most this often: plenty for a small turning figure. */
    private static final long REFRESH_NANOS = 33_000_000L;
    /** Tiles drawn for the first time per frame at most: a new row fills in over two or three frames. */
    private static final int NEW_PER_FRAME = 6;
    /** Extra tiles just outside the view drawn ahead per frame, so scrolling reveals finished pictures. */
    private static final int AHEAD_PER_FRAME = 4;
    /** A tile not shown for this long gives its picture back. */
    private static final long FORGET_NANOS = 3_000_000_000L;
    /** A tile counts as on screen if it was asked for this recently. */
    private static final long VISIBLE_NANOS = 150_000_000L;
    /** GUI figures stand upside down in model space: the same half turn vanilla's inventory figure gets. */
    private static final Quaternionf UPRIGHT = new Quaternionf().rotateZ((float) Math.PI);
    private static final Map<Object, Slot> SLOTS = new HashMap<>();
    private static int created;
    private static long lastFrame;
    private static float frameMillis = 16f;

    private TilePreviews() {}

    private static final class Slot {
        Picture picture;
        /** seenAt: asked for, on screen or just off it (keeps the picture); shownAt: actually on screen. */
        long renderedAt, seenAt, shownAt;
        int width, height, guiScale;
        float scale;
        /** A picture of the current size exists. */
        boolean drawn;
        /** Chosen this frame as one of the longest-waiting tiles. */
        boolean turn;
    }

    /**
     * One tile this frame. {@code entity} is null when the tile shows the picture it already has. A {@code hidden}
     * tile is just outside the view: its picture is drawn ahead of time but not shown.
     */
    private record Tile(Object key, EntityRenderState entity, Vector3fc translation, int x0, int y0, int x1, int y1, float scale,
                        ScreenRectangle scissorArea, ScreenRectangle bounds, boolean hidden) implements PictureInPictureRenderState {}

    /** Hooks the tiles into the GUI renderer; call once while the mod starts. */
    public static void register() {
        PictureInPictureRendererRegistry.register(context -> new Dispatcher());
    }

    /** Once per frame before the tiles: picks whose turn it is and returns the pictures of tiles long gone. */
    static void beginFrame() {
        long now = System.nanoTime();
        created = 0;
        // A smoothed frame time; a gap (the library was closed, or the game hitched) does not count.
        float elapsed = (now - lastFrame) / 1e6f;
        if (lastFrame != 0 && elapsed < 250f) frameMillis += (elapsed - frameMillis) * 0.1f;
        lastFrame = now;
        List<Slot> due = new ArrayList<>();
        var slots = SLOTS.values().iterator();
        while (slots.hasNext()) {
            Slot slot = slots.next();
            slot.turn = false;
            if (now - slot.seenAt > FORGET_NANOS) {
                if (slot.picture != null) slot.picture.close();
                slots.remove();
            } else if (slot.drawn && now - slot.shownAt < VISIBLE_NANOS && now - slot.renderedAt >= REFRESH_NANOS) due.add(slot);
        }
        due.sort(Comparator.comparingLong(slot -> slot.renderedAt));
        int turns = Math.min(refreshesPerFrame(), due.size());
        for (int i = 0; i < turns; i++) due.get(i).turn = true;
    }

    /**
     * How many pictures to redraw this frame. Quick frames can afford more, so the figures move smoothly; slow
     * frames get fewer, so the library never drags the frame rate down further.
     */
    private static int refreshesPerFrame() {
        return frameMillis < 9f ? 8 : frameMillis < 13f ? 6 : frameMillis < 19f ? 4 : 2;
    }

    /**
     * Shows the tile {@code key} in the box, {@code scale} pixels per block. {@code entity} is asked for the figure
     * only when the tile is redrawn this frame. {@code priority} tiles (the one under the pointer, the one being
     * recoloured) are redrawn every frame.
     */
    static void draw(GuiGraphicsExtractor g, Object key, boolean priority, int x0, int y0, int x1, int y1, float scale,
                     Supplier<EntityRenderState> entity) {
        // A tile scrolled wholly out of the view is not drawn at all, so it must not count as having a picture.
        ScreenRectangle scissor = g.scissorStack.peek();
        ScreenRectangle bounds = PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissor);
        if (bounds == null) return;
        long now = System.nanoTime();
        Slot slot = SLOTS.computeIfAbsent(key, k -> new Slot());
        slot.seenAt = slot.shownAt = now;
        int width = x1 - x0, height = y1 - y0, guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        boolean usable = slot.drawn && slot.width == width && slot.height == height && slot.guiScale == guiScale && slot.scale == scale;
        boolean render = priority || slot.turn;
        if (!usable && !render) {
            // No picture to fall back on: draw one now if this frame can still afford it, else leave the tile empty.
            if (created >= NEW_PER_FRAME) return;
            created++;
            render = true;
        }
        EntityRenderState figure = null;
        Vector3fc translation = null;
        if (render) {
            figure = entity.get();
            figure.lightCoords = 15728880;
            translation = UPRIGHT.transform(new Vector3f(0f, figure.boundingBoxHeight / 2f, 0f)).negate();
            slot.renderedAt = now; slot.turn = false; slot.drawn = true;
            slot.width = width; slot.height = height; slot.guiScale = guiScale; slot.scale = scale;
        }
        g.guiRenderState.addPicturesInPictureState(new Tile(key, figure, translation, x0, y0, x1, y1, scale, scissor, bounds, false));
    }

    /**
     * A tile just outside the view: drawn ahead of time (a few a frame) and kept, so a fast scroll shows finished
     * pictures instead of empty or flickering tiles. Nothing is shown for it.
     */
    static void drawAhead(GuiGraphicsExtractor g, Object key, int x0, int y0, int x1, int y1, float scale, Supplier<EntityRenderState> entity) {
        long now = System.nanoTime();
        Slot slot = SLOTS.computeIfAbsent(key, k -> new Slot());
        slot.seenAt = now;
        int width = x1 - x0, height = y1 - y0, guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        boolean usable = slot.drawn && slot.width == width && slot.height == height && slot.guiScale == guiScale && slot.scale == scale;
        if (usable || created >= NEW_PER_FRAME + AHEAD_PER_FRAME) return;
        ScreenRectangle bounds = PictureInPictureRenderState.getBounds(x0, y0, x1, y1, null);
        if (bounds == null) return;
        created++;
        EntityRenderState figure = entity.get();
        figure.lightCoords = 15728880;
        Vector3fc translation = UPRIGHT.transform(new Vector3f(0f, figure.boundingBoxHeight / 2f, 0f)).negate();
        slot.renderedAt = now; slot.turn = false; slot.drawn = true;
        slot.width = width; slot.height = height; slot.guiScale = guiScale; slot.scale = scale;
        g.guiRenderState.addPicturesInPictureState(new Tile(key, figure, translation, x0, y0, x1, y1, scale, null, bounds, true));
    }

    /** Gives every picture back, when the library closes. */
    static void release() {
        for (Slot slot : SLOTS.values()) if (slot.picture != null) slot.picture.close();
        SLOTS.clear();
    }

    /**
     * What the GUI renderer calls for each tile. It owns no picture itself: Fabric hands out one of these per tile
     * in drawing order, which changes as the page scrolls, so each tile's own picture is looked up by its key.
     */
    private static final class Dispatcher extends PictureInPictureRenderer<Tile> {
        @Override public void prepare(Tile tile, GuiRenderState gui, FeatureRenderDispatcher features, int guiScale) {
            Slot slot = SLOTS.get(tile.key());
            if (slot == null) return;
            if (slot.picture == null) slot.picture = new Picture();
            slot.picture.prepare(tile, gui, features, guiScale);
        }

        @Override public Class<Tile> getRenderStateClass() { return Tile.class; }
        @Override protected void renderToTexture(Tile tile, PoseStack pose, SubmitNodeCollector collector) {}
        @Override protected String getTextureLabel() { return "cosmetic tiles"; }
    }

    /** One tile's picture: redrawn when the tile brings a figure, shown as it is otherwise. */
    private static final class Picture extends PictureInPictureRenderer<Tile> {
        @Override protected boolean textureIsReadyToBlit(Tile tile) { return tile.entity() == null; }

        @Override protected void blitTexture(Tile tile, GuiRenderState gui) {
            if (!tile.hidden()) super.blitTexture(tile, gui);
        }

        @Override protected void renderToTexture(Tile tile, PoseStack pose, SubmitNodeCollector collector) {
            // Without a figure there is nothing to draw; that only happens if the picture was lost, and the tile
            // is then redrawn on its next turn.
            if (tile.entity() == null) return;
            Minecraft client = Minecraft.getInstance();
            client.gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            Vector3fc translation = tile.translation();
            pose.translate(translation.x(), translation.y(), translation.z());
            pose.rotate(UPRIGHT);
            client.getEntityRenderDispatcher().submit(tile.entity(), new CameraRenderState(), 0.0, 0.0, 0.0, pose, collector);
        }

        @Override public Class<Tile> getRenderStateClass() { return Tile.class; }
        @Override protected float getTranslateY(int height, int guiScale) { return height / 2.0F; }
        @Override protected String getTextureLabel() { return "cosmetic tile"; }
    }
}
