# FellesVisuals

I built FellesVisuals to change how Minecraft looks while I’m playing. The same garden can have a polished black floor with gold seams at sunset, or a sheet of moving light under a purple sky. I can switch between them, move the HUD and change the weather without leaving the world.

![A garden at dusk with the gate reflected in a dark floor traced with gold](docs/gallery/autumn-hud.png)

**Minecraft 26.3 · Fabric · Java 25 · GLSL**  
[Visual progression](docs/PROGRESSION.md) · [Cape benchmark](benchmarks/README.md) · [Build and run](#build-and-run)

## One scene, three passes

| Twilight | Snow drift | Whiteout |
| --- | --- | --- |
| ![The garden in twilight](docs/gallery/twilight-hud.png) | ![Snow crosses the gate](docs/gallery/garden-flurry.png) | ![Heavy snow obscures the trees](docs/gallery/garden-blizzard.png) |

Look at the gate in the middle. In light snow the posts still stand out against the trees. In a whiteout the gate almost disappears, but the hotbar and crosshair stay sharp.

For a closer look, open [docs/gallery/index.html](docs/gallery/index.html) locally after cloning. Drag the divider across the frame to compare nine pairs of captures, including weather, motion blur, and the cosmetics rework.

## Where to start in the code

**Why does a cape need two clocks?** A cape hangs from eleven fixed points. The other sixteen rows move in steps of 1/120 second. At 30 FPS a normal frame needs four steps. A menu full of previews gets expensive quickly, so each preview gets at most two. The fabric moves in slow motion when the menu falls behind. There’s no queue of missed steps to work through later.

On a Ryzen 5 5600X, one cape took **260 µs** per update in the world case and **130 µs** with the preview limit, measured as medians of batch averages. [Run the experiment](benchmarks/README.md) or follow the input from [ClothCapeRenderer](src/main/java/dev/felle/visuals/cosmetics/ClothCapeRenderer.java) into [ClothSim](src/main/java/dev/felle/visuals/cosmetics/ClothSim.java). The [dynamics tests](src/test/java/dev/felle/visuals/cosmetics/ClothDynamicsTests.java) exercise turns, landings, sudden stops and very light wind.

**What happens at 4K?** A texture four times wider and taller than a 3840 × 2160 display would take about 506 MiB in RGBA8. [SkyRenderDimensions](src/main/java/dev/felle/visuals/sky/SkyRenderDimensions.java) separates sampling at native resolution from allocating a larger target. For a scaled target it halves the requested scale until both the device limit and the 256 MiB budget allow it. [Sizing tests](src/test/java/dev/felle/visuals/SkyRenderDimensionsTest.java) cover the fallback.

| Aether | Singularity |
| --- | --- |
| ![Ringed planet above pink clouds](docs/gallery/aether-hero.png) | ![Light bends around a black hole](docs/gallery/singularity-hero.png) |

## Build and run

Use JDK 25. Put these two compile dependencies in a local `libs/` directory. The mod does not bundle them.

- [Mod Menu](https://modrinth.com/mod/modmenu/versions) as `modmenu-21.0.1.jar`
- [Sodium](https://modrinth.com/mod/sodium/versions) as `sodium-fabric-0.9.2+mc26.3.jar`

```powershell
.\gradlew.bat build
.\gradlew.bat runClient
```

On macOS or Linux use `./gradlew`. To play outside the development client, install Fabric Loader 0.20.1 and Fabric API 0.165.0+26.3, then put `build/libs/FellesVisuals-0.13.0.jar` in the instance’s `mods` directory. Press **K** or run `/fellesvisuals`. Start with **Custom Ground**, then open **Clouds & Weather**, **Cosmetics**, or **Sound Equalizer** (live OpenAL Soft bass boost, presets, and optional 10-band EQ). Cosmetic sync stays off without a separate backend configuration.

The build runs the behavioral checks and parses the sky shaders. A passing shader test still leaves driver behavior and the final picture to check in game.

[Sky and surfaces](docs/SKY.md) · [Cloth and weather](docs/CLOTH-WEATHER.md) · [Cosmetics](docs/SELECTED-COSMETICS.md) · [Interface](docs/UI-LAB.md) · [Music visualizer](docs/music-visualizer.md)

## Development

I developed FellesVisuals with AI assistance. That includes help writing code, putting together the benchmark and documenting the project. This repository starts with the 0.13.0 snapshot. The earlier visual work is in the saved comparisons.


## 14 December 2026 · FClient integration recovery

The opaque Sodium shadow pipeline now handles the two-argument 0.9.2 compiler and three-argument 0.9.4 compiler through an exact one-handler Mixin group. The newer variant carries spherical fog and subtracts the region camera offset for both projections. Keep 0.9.2 as the primary control until full visual and performance qualification. No shader-pack compatibility claim follows from loading the terrain renderer.

Idle postprocessing avoids redundant view and disabled motion history work. Remote cosmetics rotate through known players in bounded batches after servicing unseen arrivals. The transport is built only on first use. Check UI, reload, multiplayer and cosmetic service behavior separately from isolated effects-off screens.

### Idle particle pools

An empty Kill Lab pool skips the update scan and the geometry pass. Delayed rings and continuous emitters keep the pool awake. Pixel dust still advances independently. Empty rain pools avoid repeated clears and stop before pipeline lookup. Both pools wake on new work. The rainDropletTest and killIdleTest tasks check expiry, clear and wake behavior. A seeded simulation matched 8,000 frames across the two FClient recovery builds, covering all ten effect choices and rain pool wraparound. This validates simulation state for the fixture. General pixel parity still needs a separate rendering comparison.
