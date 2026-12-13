package dev.felle.visuals.portal;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Finds the Nether and End portals around you and draws the portal look over them. Portal blocks are gathered every
 * half second from chunk sections whose palette can hold them, joined into rectangular panels, and each panel is
 * drawn as one surface just in front of the vanilla faces (which it hides).
 */
public final class PortalSurfaces {
    private static final int RADIUS_CHUNKS = 8, SECTIONS_UP_DOWN = 5, SCAN_TICKS = 10;
    /** Half the vanilla Nether portal's thickness (it is 4 pixels thick), plus a hair so ours draws in front. */
    private static final float SKIN = 2f / 16f + 0.003f, END_TOP = 12f / 16f + 0.003f;

    /** A rectangle of portal blocks: axis 0 spans x (faces z), 1 spans z (faces x), 2 lies flat (End). */
    record Panel(int axis, boolean end, double cx, double cy, double cz, float halfU, float halfV) {}

    private static List<Panel> panels = List.of();
    private static int ticks;
    /** Set when a portal block appears or goes: the next tick scans instead of waiting for the periodic one. */
    private static volatile boolean changed;

    private PortalSurfaces() {}

    public static boolean isPortal(BlockState state) { return state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL); }

    public static void rescanSoon() { changed = true; }

    public static void tick(Minecraft client) {
        if (client.level == null || client.player == null) { panels = List.of(); return; }
        PortalSettings s = Portals.settings();
        if (!s.netherEnabled && !s.endEnabled) { panels = List.of(); return; }
        if (++ticks % SCAN_TICKS != 0 && !changed) return;
        changed = false;
        panels = scan(client.level, client.player.blockPosition(), s.netherEnabled, s.endEnabled);
    }

    private static List<Panel> scan(ClientLevel level, BlockPos centre, boolean nether, boolean end) {
        Set<Long> alongX = new HashSet<>(), alongZ = new HashSet<>(), flat = new HashSet<>();
        int cx = centre.getX() >> 4, cz = centre.getZ() >> 4, cy = centre.getY() >> 4;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = cx - RADIUS_CHUNKS; x <= cx + RADIUS_CHUNKS; x++) {
            for (int z = cz - RADIUS_CHUNKS; z <= cz + RADIUS_CHUNKS; z++) {
                LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = cy - SECTIONS_UP_DOWN; sy <= cy + SECTIONS_UP_DOWN; sy++) {
                    int index = sy - level.getMinSectionY();
                    if (index < 0 || index >= sections.length) continue;
                    LevelChunkSection section = sections[index];
                    if (section.hasOnlyAir() || !section.maybeHas(state -> nether && state.is(Blocks.NETHER_PORTAL) || end && state.is(Blocks.END_PORTAL))) continue;
                    for (int i = 0; i < 4096; i++) {
                        int lx = i & 15, ly = i >> 8, lz = (i >> 4) & 15;
                        BlockState state = section.getBlockState(lx, ly, lz);
                        pos.set((x << 4) + lx, (sy << 4) + ly, (z << 4) + lz);
                        if (nether && state.is(Blocks.NETHER_PORTAL)) {
                            (state.getValue(NetherPortalBlock.AXIS) == Direction.Axis.X ? alongX : alongZ).add(pos.asLong());
                        } else if (end && state.is(Blocks.END_PORTAL)) {
                            flat.add(pos.asLong());
                        }
                    }
                }
            }
        }
        List<Panel> out = new ArrayList<>();
        join(alongX, 0, false, out);
        join(alongZ, 1, false, out);
        join(flat, 2, true, out);
        return List.copyOf(out);
    }

    /** Joins touching blocks of one kind into panels, each the bounding rectangle of its group. */
    private static void join(Set<Long> blocks, int axis, boolean end, List<Panel> out) {
        Set<Long> left = new HashSet<>(blocks);
        while (!left.isEmpty()) {
            long start = left.iterator().next();
            left.remove(start);
            ArrayDeque<Long> queue = new ArrayDeque<>(List.of(start));
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            while (!queue.isEmpty()) {
                BlockPos p = BlockPos.of(queue.poll());
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
                for (Direction d : Direction.values()) {
                    long next = p.relative(d).asLong();
                    if (left.remove(next)) queue.add(next);
                }
            }
            double cx = (minX + maxX + 1) / 2.0, cy = (minY + maxY + 1) / 2.0, cz = (minZ + maxZ + 1) / 2.0;
            float spanX = maxX + 1 - minX, spanY = maxY + 1 - minY, spanZ = maxZ + 1 - minZ;
            out.add(switch (axis) {
                case 0 -> new Panel(0, end, cx, cy, cz, spanX / 2f, spanY / 2f);
                case 1 -> new Panel(1, end, cx, cy, cz, spanZ / 2f, spanY / 2f);
                default -> new Panel(2, end, cx, minY + END_TOP, cz, spanX / 2f, spanZ / 2f);
            });
        }
    }

    public static void render(LevelRenderContext context) {
        if (panels.isEmpty()) return;
        var camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null) return;
        double x = camera.pos.x, y = camera.pos.y, z = camera.pos.z;
        List<Panel> near = panels.stream().filter(p -> {
            double dx = p.cx - x, dy = p.cy - y, dz = p.cz - z;
            return dx * dx + dy * dy + dz * dz < 160 * 160;
        }).toList();
        if (near.isEmpty()) return;
        Portals.prepareWorld();
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Portals.SURFACE, (pose, out) -> {
            for (Panel panel : near) emit(pose, out, panel, x, y, z);
        });
    }

    /** The panel's face(s): both sides of a Nether portal, the top of an End portal. */
    private static void emit(PoseStack.Pose pose, VertexConsumer out, Panel p, double camX, double camY, double camZ) {
        float cx = (float) (p.cx - camX), cy = (float) (p.cy - camY), cz = (float) (p.cz - camZ);
        int color = 0xFF000000 | Math.round(Math.min(255f, p.halfU * 10f)) << 16 | Math.round(Math.min(255f, p.halfV * 10f)) << 8 | (p.axis + (p.end ? 4 : 0));
        float u = p.halfU, v = p.halfV;
        if (p.axis == 2) {
            quad(pose, out, color, u, v, (a, b) -> new float[] {cx + a, cy, cz + b});
            return;
        }
        for (float side : new float[] {-SKIN, SKIN}) {
            if (p.axis == 0) quad(pose, out, color, u, v, (a, b) -> new float[] {cx + a, cy + b, cz + side});
            else quad(pose, out, color, u, v, (a, b) -> new float[] {cx + side, cy + b, cz + a});
        }
    }

    @FunctionalInterface
    private interface Plane { float[] at(float a, float b); }

    /** One rectangle with corners ±halfU, ±halfV in its plane; uv is that same in-plane position. */
    private static void quad(PoseStack.Pose pose, VertexConsumer out, int color, float halfU, float halfV, Plane plane) {
        float[][] corners = {{-halfU, -halfV}, {halfU, -halfV}, {halfU, halfV}, {-halfU, halfV}};
        for (float[] c : corners) {
            float[] p = plane.at(c[0], c[1]);
            out.addVertex(pose, p[0], p[1], p[2]).setUv(c[0], c[1]).setColor(color);
        }
    }
}
