package dev.felle.visuals.mixin;

import dev.felle.visuals.sky.VisualClock;
import net.minecraft.client.ClientClockManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.clock.ClockInstance;
import net.minecraft.world.clock.ClockManager;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.timeline.AttributeTrackSampler;
import net.minecraft.world.timeline.Timeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Sample the dimension's own visual keyframes at the chosen hour, before weather and biome modifiers. */
@Mixin(EnvironmentAttributeSystem.Builder.class)
abstract class VisualTimelineMixin {
    @Redirect(method = "addTimelineLayerForAttribute", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/timeline/Timeline;createTrackSampler(Lnet/minecraft/world/attribute/EnvironmentAttribute;Lnet/minecraft/world/clock/ClockManager;)Lnet/minecraft/world/timeline/AttributeTrackSampler;"))
    private <V> AttributeTrackSampler<V, ?> fellesvisuals$visualClock(Timeline timeline, EnvironmentAttribute<V> attribute, ClockManager clocks) {
        if (!(clocks instanceof ClientClockManager) || !timeline.clock().is(WorldClocks.OVERWORLD)
                || !BuiltInRegistries.ENVIRONMENT_ATTRIBUTE.getKey(attribute).getPath().startsWith("visual/")) {
            return timeline.createTrackSampler(attribute, clocks);
        }
        ClockInstance world = clocks.getInstance(timeline.clock());
        var visual = new VisualClock(world);
        return timeline.createTrackSampler(attribute, clock -> visual);
    }
}
