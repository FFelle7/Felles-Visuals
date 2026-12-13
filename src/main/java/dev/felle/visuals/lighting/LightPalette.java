package dev.felle.visuals.lighting;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The colour each light source gives off. Known lights have hand-tuned colours (soul fire is blue, redstone
 * red, froglights their own tints...); any other light-emitting block uses its own map colour, saturated
 * and brightened, so every light source has a colour of its own.
 */
public final class LightPalette {
    private static final Map<String, Integer> KNOWN = new HashMap<>();
    private static Map<Block, Integer> resolved;

    static {
        warm(0xFFB977, "torch", "wall_torch", "lantern", "campfire", "fire", "candle", "jack_o_lantern", "furnace", "smoker", "blast_furnace");
        put(0x6CCBFF, "soul_torch", "soul_wall_torch", "soul_lantern", "soul_campfire", "soul_fire");
        put(0xFF5640, "redstone_torch", "redstone_wall_torch", "redstone_ore", "deepslate_redstone_ore");
        put(0xFF9A6A, "redstone_lamp");
        put(0xFFDDA0, "glowstone");
        put(0xCFF4FF, "sea_lantern", "conduit");
        put(0xFFB27A, "shroomlight");
        put(0xF4EEFF, "end_rod", "light");
        put(0xC394FF, "amethyst_cluster", "large_amethyst_bud", "medium_amethyst_bud", "small_amethyst_bud", "crying_obsidian", "respawn_anchor", "nether_portal", "end_gateway");
        put(0x5FE0D6, "sculk_sensor", "calibrated_sculk_sensor", "sculk_catalyst", "sculk_shrieker");
                put(0xFFE28A, "ochre_froglight");
        put(0x9CFF7A, "verdant_froglight");
        put(0xFF9AE0, "pearlescent_froglight");
        put(0x8CF08A, "copper_torch", "copper_wall_torch", "copper_lantern");
        put(0xFF8A40, "lava", "magma_block");
        put(0x8CE8C4, "glow_lichen", "cave_vines", "cave_vines_plant");
        put(0xC8F2FF, "beacon");
        put(0xFFC36B, "copper_bulb", "exposed_copper_bulb", "weathered_copper_bulb", "oxidized_copper_bulb",
                "waxed_copper_bulb", "waxed_exposed_copper_bulb", "waxed_weathered_copper_bulb", "waxed_oxidized_copper_bulb");
        put(0xE0FF9A, "brewing_stand");
        put(0xD6B0FF, "enchanting_table", "ender_chest", "end_portal_frame");
        put(0xFF7A3A, "creaking_heart");
        put(0x9FD8FF, "firefly_bush");
    }

    private static void warm(int rgb, String... ids) { put(rgb, ids); }

    private static void put(int rgb, String... ids) { for (String id : ids) KNOWN.put(id, rgb); }

    private LightPalette() {}

    private static Map<Block, Integer> glow;

    /**
     * Light strength (0..15) we treat a block as having: its real light level for known lights (even dim ones
     * like amethyst buds and sculk sensors), real level 6+ for any other block, and a soft glow for sculk and
     * amethyst blocks that give no vanilla light at all.
     */
    public static int strength(BlockState state) {
        int emission = state.getLightEmission();
        if (glow == null) {
            Map<Block, Integer> map = new HashMap<>();
            for (String id : new String[] {"sculk", "sculk_vein", "amethyst_block", "budding_amethyst"})
                BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(id)).ifPresent(block -> map.put(block, id.equals("sculk_vein") ? 2 : 3));
            for (String id : new String[] {"sculk_sensor", "calibrated_sculk_sensor", "sculk_catalyst", "sculk_shrieker", "amethyst_cluster",
                    "large_amethyst_bud", "medium_amethyst_bud", "small_amethyst_bud"})
                BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(id)).ifPresent(block -> map.put(block, 6));
            glow = map;
        }
        Integer extra = glow.get(state.getBlock());
        if (extra != null) return Math.max(emission, extra);
        return emission >= 6 ? emission : 0;
    }

    /** RGB (0xRRGGBB) of the light this block gives off. */
    public static int color(BlockState state, BlockGetter level, BlockPos pos) {
        if (resolved == null) {
            Map<Block, Integer> map = new HashMap<>();
            KNOWN.forEach((id, rgb) -> BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(id)).ifPresent(block -> map.put(block, rgb)));
            // Coloured candles glow in their own colour.
            for (String colour : new String[] {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray",
                    "cyan", "purple", "blue", "brown", "green", "red", "black"})
                BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(colour + "_candle")).ifPresent(block -> map.put(block, -1));
            resolved = map;
        }
        Integer known = resolved.get(state.getBlock());
        if (known != null && known != -1) return known;
        return vivid(state.getMapColor(level, pos).col);
    }

    /** Pushes a block's map colour toward a saturated, bright light colour. */
    static int vivid(int rgb) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max < 0.05f) return 0xFFD0A0;
        float grey = (r + g + b) / 3f, boost = max - min < 0.08f ? 0.6f : 1.15f;
        r = grey + (r - grey) * boost; g = grey + (g - grey) * boost; b = grey + (b - grey) * boost;
        float scale = 1f / Math.max(0.01f, Math.max(r, Math.max(g, b)));
        // A colourless block (white/grey) gives a soft warm white.
        if (max - min < 0.08f) return 0xFFE8D0;
        return Math.round(Math.clamp(r * scale, 0f, 1f) * 255) << 16 | Math.round(Math.clamp(g * scale, 0f, 1f) * 255) << 8 | Math.round(Math.clamp(b * scale, 0f, 1f) * 255);
    }
}
