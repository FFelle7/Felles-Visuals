package dev.felle.visuals.pvp;

import dev.felle.visuals.FellesVisualsClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Development-only regression for material coverage while water is placed, flows, and is removed. */
public final class GroundWaterSmoke {
    private final Minecraft client;
    private final String runId;
    private final StringBuilder report;
    private final int baseX, baseZ;
    private int stage, wait, readyWait;

    public GroundWaterSmoke(Minecraft client, String runId, StringBuilder report) {
        this.client = client; this.runId = runId; this.report = report;
        baseX = client.player.blockPosition().getX() & ~15;
        baseZ = client.player.blockPosition().getZ() & ~15;
        var s = FellesVisualsClient.settings();
        s.ironArena = true; s.arenaAllBlocks = false;
        s.arenaBlocks = new ArrayList<>(List.of("minecraft:grass_block", "minecraft:iron_block"));
        s.arenaStyle = ArenaStyle.GLASS_MIRROR; s.arenaFog = 0; s.arenaReflectEntities = false;
        s.arenaPetalDensity = 0; s.arenaMotion = 0;
        var server = client.getSingleplayerServer(); var id = client.player.getUUID();
        server.execute(() -> {
            var level = server.overworld();
            var commands = server.getCommands(); var source = server.createCommandSourceStack().withSuppressedOutput();
            // Keep the selected grass from randomly turning into unselected dirt under source water.
            commands.performPrefixedCommand(source, "gamerule minecraft:random_tick_speed 0");
            commands.performPrefixedCommand(source, "time resume");
            commands.performPrefixedCommand(source, "time set 6000");
            commands.performPrefixedCommand(source, command("fill 7 158 -9 25 163 22 air"));
            commands.performPrefixedCommand(source, command("fill 8 159 -8 24 159 20 grass_block"));
            commands.performPrefixedCommand(source, command("fill 8 159 8 24 159 9 iron_block"));
            commands.performPrefixedCommand(source, command("setblock 10 160 18 oak_slab[waterlogged=true]"));
            commands.performPrefixedCommand(source, command("setblock 12 160 18 stone"));
            commands.performPrefixedCommand(source, command("fill 21 160 17 23 160 19 glass"));
            commands.performPrefixedCommand(source, command("setblock 22 160 18 lava"));
            var player = server.getPlayerList().getPlayer(id);
            player.teleportTo(level, baseX + 16.5, 169, baseZ - 6.5, Set.of(), 0, 35, true);
            player.getAbilities().flying = true; player.onUpdateAbilities();
        });
    }

    public boolean tick() {
        if (wait-- > 0) return false;
        if (stage == 0 && !IronArena.isFloor(pos(15, 159, 4))) {
            require(++readyWait < 30, "Dry floor fixture did not become ready: " + client.level.getBlockState(pos(15, 159, 4)));
            wait = 20; return false;
        }
        checkExposureRules();
        switch (stage++) {
            case 0 -> {
                require(IronArena.isFloor(pos(15, 159, 4)), "Dry grass floor has custom material");
                shot("dry");
                var server = client.getSingleplayerServer();
                server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command("setblock 15 160 4 water")));
                wait = 180;
            }
            case 1 -> {
                require(client.level.getFluidState(pos(15, 160, 4)).isSource(), "Water source arrived");
                require(client.level.getFluidState(pos(16, 160, 4)).is(FluidTags.WATER), "Water flowed across chunk boundary");
                require(client.level.getFluidState(pos(15, 160, 8)).is(FluidTags.WATER), "Water covers selected iron as well as grass");
                for (var pos : List.of(pos(15, 159, 4), pos(16, 159, 4), pos(15, 159, 8))) {
                    require(IronArena.isFloor(pos), "Custom material survives source/flow on selected grass and iron: " + pos + " " + client.level.getBlockState(pos));
                }
                require(!IronArena.isFloor(pos(15, 160, 4)), "Water itself is not a replacement floor");
                require(!IronArena.isFloor(pos(10, 159, 18)), "Waterlogged slab still occludes floor below it");
                require(!IronArena.isFloor(pos(12, 159, 18)), "Solid block still occludes floor");
                require(!IronArena.isFloor(pos(22, 159, 18)), "Lava still occludes floor");
                shot("water");
                var server = client.getSingleplayerServer();
                server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command("fill 7 160 -9 25 163 16 air replace water")));
                wait = 100;
            }
            default -> {
                require(client.level.getFluidState(pos(15, 160, 4)).isEmpty(), "Water removed");
                require(IronArena.isFloor(pos(15, 159, 4)) && IronArena.isFloor(pos(16, 159, 4)), "Custom material stays after removing water");
                // Exercise the same policy with the all-blocks selection as well.
                if (!FellesVisualsClient.settings().arenaAllBlocks) {
                    FellesVisualsClient.settings().arenaAllBlocks = true;
                    var server = client.getSingleplayerServer();
                    server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command("setblock 15 160 4 water")));
                    stage = 1; wait = 180; return false;
                }
                report.append("Custom Ground retained grass and iron under source/flowing water across x=15/16, in selected and all-blocks modes; waterlogged solids and lava stay occluded.\n");
                return true;
            }
        }
        return false;
    }

    private void checkExposureRules() {
        var pos = pos(15, 160, 4);
        for (boolean above : new boolean[]{false, true}) {
            require(ArenaFloorCache.openForMaterial(Blocks.WATER.defaultBlockState(), client.level, pos, above), "Source water preserves tops and banks");
            var flowing = Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 4);
            require(ArenaFloorCache.openForMaterial(flowing, client.level, pos, above), "Flowing water preserves tops and banks");
            require(!ArenaFloorCache.openForMaterial(Blocks.LAVA.defaultBlockState(), client.level, pos, above), "Lava stays occluded");
            require(!ArenaFloorCache.openForMaterial(Blocks.STONE.defaultBlockState(), client.level, pos, above), "Opaque neighbors stay occluded");
        }
    }

    private void shot(String phase) {
        Screenshot.grab(client.gameDirectory, "ground-water-" + runId + "-" + phase + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> {});
    }
    private BlockPos pos(int x, int y, int z) { return new BlockPos(baseX + x, y, baseZ + z); }
    private String command(String text) {
        var words = text.split(" ");
        words[1] = Integer.toString(baseX + Integer.parseInt(words[1]));
        words[3] = Integer.toString(baseZ + Integer.parseInt(words[3]));
        if (words[0].equals("fill")) {
            words[4] = Integer.toString(baseX + Integer.parseInt(words[4]));
            words[6] = Integer.toString(baseZ + Integer.parseInt(words[6]));
        }
        return String.join(" ", words);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
