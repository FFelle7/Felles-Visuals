package dev.felle.visuals.weatherqa;

import dev.felle.visuals.FellesVisualsClient;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

/** Fixed-seed real forest and village. Run each camera path once for warmup, then in ABBA order. */
final class ShadowRoutes {
    private int location, pass, tick, count;
    private volatile BlockPos origin;
    private boolean locating, measuring;
    private long previous;
    private int litFrames;
    private final long[] samples = new long[32768];
    private final StringBuilder report = new StringBuilder("scene,pass,shadows,frames,median_ms,p95_ms\n");

    void frame() {
        long now = System.nanoTime();
        if (measuring && previous != 0 && count < samples.length) {
            samples[count++] = now-previous;
            if (dev.felle.visuals.lighting.SunShadows.receiving()) litFrames++;
        }
        previous = now;
    }

    boolean tick(Minecraft mc) {
        if (origin == null) {
            if (!locating) locate(mc);
            return false;
        }
        boolean enabled = pass == 0 || pass == 2 || pass == 3;
        if (tick == 0) {
            FellesVisualsClient.settings().betterShadows = enabled;
            count = litFrames = 0;
            previous = 0;
        }
        // The identical twelve-second walk and pan starts after six seconds of settling.
        double t = Math.clamp((tick-120)/240.0,0,1);
        mc.player.snapTo(origin.getX()+0.5+8*t,origin.getY()+1,origin.getZ()-8+8*t, -32+(float)t*68,24);
        if (pass == 0 && tick == 240) {
            String name = location == 0 ? "forest-route.png" : "village-route.png";
            net.minecraft.client.Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,message -> {});
        }
        measuring = pass > 0 && tick >= 120 && tick < 360;
        if (++tick < 360) return false;
        measuring = false;
        if (pass > 0 && count > 0) {
            if (enabled && litFrames < count * 0.95 || !enabled && litFrames != 0)
                throw new AssertionError("Unexpected sunlight pass coverage: "+litFrames+"/"+count);
            Arrays.sort(samples,0,count);
            String line = String.format(Locale.ROOT,"%s,%d,%s,%d,%.3f,%.3f%n",location==0?"forest":"village",pass,
                    enabled,count,samples[count/2]/1e6,samples[(int)Math.ceil(count*.95)-1]/1e6);
            report.append(line);
            System.out.print("Shadow benchmark "+line);
            try { Files.writeString(mc.gameDirectory.toPath().resolve("shadow-benchmark.csv"),report); }
            catch (java.io.IOException e) { throw new IllegalStateException(e); }
        }
        tick = 0;
        if (++pass < 5) return false;
        pass = 0;
        origin = null;
        locating = false;
        return ++location == 2;
    }

    private void locate(Minecraft mc) {
        locating = true;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        int scene = location;
        server.execute(() -> {
            var level = server.overworld();
            var player = server.getPlayerList().getPlayer(id);
            var start = player.blockPosition().offset(512,0,512);
            BlockPos nearest = scene == 0
                ? level.findClosestBiome3d(b -> b.is(Biomes.FOREST),start,4096,32,64).getFirst()
                : level.findNearestMapStructure(StructureTags.VILLAGE,start,100,false);
            if (nearest == null) throw new IllegalStateException("Benchmark location unavailable");
            // ServerLevel.getHeightmapPos returns the world floor for an unloaded chunk.
            // Generate the full route before querying height and keep the camera clear of roofs/leaves.
            int top = level.getMinY();
            for (int i=0; i<=8; i++) {
                int x=nearest.getX()+i, z=nearest.getZ()-8+i;
                var chunk = level.getChunk(x>>4,z>>4);
                top = Math.max(top,chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15));
            }
            var surface = new BlockPos(nearest.getX(),top+2,nearest.getZ());
            System.out.println("Shadow route "+scene+" above-ground Y="+surface.getY());
            var source = player.createCommandSourceStack().withSuppressedOutput();
            server.getCommands().performPrefixedCommand(source,"gamemode spectator");
            player.teleportTo(level,surface.getX()+.5,surface.getY()+1,surface.getZ()-8,java.util.Set.of(),-32,14,true);
            server.getCommands().performPrefixedCommand(source,"summon sheep "+surface.getX()+" "+(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,surface.getX(),surface.getZ())+1)+" "+surface.getZ());
            origin = surface;
        });
    }
}
