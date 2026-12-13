package dev.felle.visuals.sky;

import dev.felle.visuals.FellesVisualsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.clock.ClockInstance;
import net.minecraft.world.level.dimension.DimensionType;

/** Clock view used only by the Overworld client visual timeline samplers. */
public record VisualClock(ClockInstance world) implements ClockInstance {
    public long totalTicks() {
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) return world.totalTicks();
        return FellesVisualsClient.settings().visualClockTicks(world.totalTicks());
    }

    public float partialTick() { return world.partialTick(); }
    public float rate() { return world.rate(); }
    public boolean isPaused() { return world.isPaused(); }
}
