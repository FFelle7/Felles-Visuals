# FellesVisuals sky

Client-side Fabric mod for **Minecraft 26.3**, Java 25. The sky feature is independent of server mods.

## Install

Use Fabric Loader 0.20.1 or newer and Fabric API for Minecraft 26.3. Put the release JAR from `build/libs` in the instance's `mods` directory along with Fabric API. Replace older FellesVisuals JARs. The `-sources.jar` is for development. Press **M** for the music visualizer.

Press **K** (rebindable under Controls), or run **`/fellesvisuals`**, to open the **FellesVisuals hub**: one liquid-glass settings window for Sky, Weather, Music and True Cinema (**M** / `/fellesvisuals music` opens it on the Music page). Changes preview live and save when the hub closes, in `config/fellesvisuals.json` and `config/fellesvisuals-music.json`.

All skies are lit in linear HDR and graded once with a filmic (ACES) curve, aiming for restrained, cinematic images rather than saturated effects.

- **Singularity**: a black hole with a photon ring, a tilted accretion disc and stars lensed around it. It takes no weather clouds.
- **Galaxy:** a distant ringed planet over a navy, near-black sky with wispy lavender and blue dust. The planet has soft turbulent latitude bands, a gibbous terminator, a thin blue atmospheric limb and a faint rim; its ring is tipped toward you so the near side passes in front of the disc and the far side behind it, with ringlets, a dark division, the planet's shadow on the ring and the ring's shadow on the planet.
- **Eclipse:** a clear night (no clouds) with a dark disc, a thin defined silver-white inner corona and fine, uneven streamers; a faint silver-blue band lights the horizon. Stars are thinned by about 45%.
- **Nebula** has an indigo night with broad violet emission clouds, bright knots and dark dust lanes.
- **Caustics:** rippling underwater-style light lines drifting across a teal sky.
- **Lightning** (sky style): electric veins in an open violet-navy storm sky, with no clouds; the web and its violet air wrap all the way round, below the horizon too, and distant terrain fades into the same violet. Recoloured by its hue setting.
- **Azure:** a deep, saturated blue day with wind-swept white cirrus over a pale cyan horizon.
- **Afterglow:** violet overhead through pink to orange, the sun sitting on the western horizon, the first stars above, scattered clouds rimmed orange.
- **Overcast:** a continuous ceiling of dark slate clouds fading into a grey horizon.
- **Daybreak:** a teal-green dawn with a golden sun on the eastern horizon, peach clouds.
- **Twilight:** indigo fading to pink at the horizon, a crescent moon and pink-lit wisps among a few stars.
- **Polar Night:** a deep blue night with blue-cyan aurora ribbons in the north, moonlit cumulus low down and a bright horizon line.
- Azure, Afterglow, Overcast, Daybreak, Twilight and Polar Night follow the day: each has its own palette for day, dusk and dawn, and night, with the real sun, moon and stars. Volumetric clouds drift in front of their painted clouds; The Clouds switch and *Coverage* only change the volumetric ones; the painted ones always stay. Distant terrain fades into the sky's horizon colour for that hour.
- **Sky time: World / Choose hour** holds the sky at any hour from 0:00 to 24:00 (midnight, 6:00 sunrise, noon, 18:00 sunset). Client sky lighting, terrain fog and directional shadows follow the selected hour. An old "Always night" setting becomes midnight.
- Natural, Cosmic, Solstice, Norrland and Inferno are retired; a config that used one falls back to Azure. Only Afterglow, Daybreak and Polar Night have a star band.
- Moonlight and twilight wash out faint deep-sky light first, as in a real night.
- **Balanced / High / Ultra / REAL:** 24 / 48 / 96 / 128 integration steps through the cloud volume. REAL is the highest detail tier and uses more GPU time.
- **Sky resolution: 1x / 2x / 4x:** 1x is the default for performance; 2x renders the sky at twice the window width and height before a gamma-correct four-sample resolve. Optional 4x uses sixteen samples per output pixel. World geometry and HUD remain at native resolution. This is independent of cloud-detail quality. Texture limits and a 256 MiB sky-target cap can reduce the requested scale; allocation failures fall back to native resolution and are logged.
- **Sky clouds: On / Off** removes the mod's procedural clouds while retaining the coverage setting for when clouds are enabled again. The custom sky suppresses vanilla cube clouds while it is active.
- **Moon: On / Off** removes the moon, its halo and its light on the sky and clouds (a moonless night).
- Brightness, cloud coverage and animation speed can be adjusted. Set animation speed to zero to freeze the procedural motion.

The sky uses analytic procedural shading, without a raster skybox texture. Antialiased celestial edges and gradient dithering reduce jaggedness and color banding. A monitor still has finite pixels; this does not promise that pixels can never be seen.

The replacement applies to Overworld skies. Nether/End skies and underwater/lava/powder-snow fog use vanilla rendering. The custom sky preserves terrain depth, blends into horizon fog, and follows world daylight/weather. A shader failure logs an error and falls back to vanilla; a resource reload retries it.

Walking bob no longer changes the sky rays. The sky uses the clean camera projection and orientation, while real camera turns and FOV changes still apply. Star projections overlap smoothly across the sphere, and the Milky Way dust lane joins periodically across longitude wrapping. REAL adds more nebula detail, finer dust erosion and denser aurora integration as well as increasing cloud samples. Subpixel noise frequencies are filtered to reduce shimmer.

## Weather

- **Your weather: World / Clear / Rain / Storm** is a client-side override: only what you see and hear changes, never the server's weather. It eases in and out over about two seconds, applies only where the dimension has weather, and follows biomes (snow in cold biomes, nothing in deserts). Vanilla rain particles, rain sounds and rain fog follow it.
- **Rain is a clean mist:** the sky becomes a smooth gradient in exactly the world's fog colour (no cloud deck), and the world fog becomes a light, neutral grey-blue mist (vanilla's blue-purple rain tint is neutralised). The near field stays clear: the haze starts at about 40% of *Mist distance* and closes in at it, a little nearer in a thunderstorm. Clouds and stars are skipped entirely under rain.
- **Lightning:** while it thunders (from the server or the override), distant forked bolts glow through the mist and light it softly. Thunder arrives after a delay of distance ÷ speed of sound, from the strike's direction; near strikes flash the world. Real server lightning also lights the sky toward the actual bolt. Return strokes are at least 350 ms apart and strikes never overlap, so the sky never peaks more than three times in any second; Minecraft's **Hide Lightning Flashes** option reduces bolts to a faint glow. Each flash also briefly lifts sky light on the world (treetops, open ground) and the distant haze, following the same strokes, so the three-peaks-per-second limit holds; Hide Lightning Flashes turns this off.
- **Premium rain & snow** enables the mist and replaces the rain and snow textures with faint, fine streaks and soft flakes. Off restores vanilla rain.
- The Weather page has a **Strike lightning** preview.

## Settings hub

One window for every module, in a frosted "liquid glass" style over the blurred world: a sidebar with a gliding selection, Lunar-style module cards with switches on the home page, a live status line per module, grouped settings cards with animated switches, segmented selectors, sliders and colour swatches, smooth scrolling and a hint bar describing the hovered setting. Shapes are drawn at physical-pixel resolution with anti-aliased corner masks, so they stay crisp at every GUI scale. Enabling True Cinema the first time still shows its photosensitivity warning.

## Build and validation

```powershell
.\gradlew.bat check build
.\gradlew.bat runClient
```

`weatherTest` simulates ten minutes of heavy storm with server strikes and previews and proves no rolling second holds more than three flash peaks; it also checks thunder delay, calm-weather silence, flash decay and weather settings. Settings regression tests cover persistence, sky-resolution validation, toggles, legacy configs, malformed files, enum values and numeric bounds. `skyProjectionTest` reproduces Minecraft's bobbed world matrix and verifies sky rays stay invariant, while camera turns and FOV still work. `skyRenderDimensionsTest` checks exact 1x/2x/4x sizes, GPU limits and memory bounds. `skyShaderCompileTest` compiles the sky and resolve GLSL shaders to SPIR-V. These tasks are wired into `check`.

For sky changes, inspect the running game as well: walk with view bobbing enabled, look below the horizon from elevated terrain, compare the moon, and toggle clouds in each atmosphere. Settings tests and compilation alone do not verify those visuals. REAL's frame cost depends on the GPU and resolution; previous High-quality performance measurements do not measure REAL.

```powershell
.\gradlew.bat runSmokeClient
.\gradlew.bat skyPreview   # look-development: renders every sky offscreen to build/sky-preview with GPU timings and a star-flicker measurement
.\gradlew.bat skyPreview '-PpreviewArgs=--layers build/sky-layers'  # time the shared cloud and aurora layer and check it against direct rendering
.\gradlew.bat skyPreview '-PpreviewArgs=--seams build/sky-seam-regression/fixed'
```

The optional development-only smoke mod creates a fresh QA world under `run-sky/saves`. It captures day/night variants, REAL skies, moon/cloud toggles, the lower horizon, frozen walking phases, the settings screen and matched native/2x/4x renders. It asserts walking phases leave the sky unchanged, verifies actual target dimensions, and measures render throughput after warmup with VSync and frame caps disabled. Reports and screenshots are under `run-sky`. Settings and client options are restored afterward. Its code is excluded from the release JAR.

Compatibility with Iris shader packs, Sodium, other sky-replacement mods, and the Vulkan backend has not been established. The sky has been exercised with vanilla rendering on OpenGL; this does not certify every GPU, weather state, game effect or mod combination.

The 0.5.0 GPU seam regression checks 460,800 neighboring ray pairs across all 12 former cube edges, plus the Milky Way longitude wrap and a populated-star control. The corrected shader passes; the saved previous shader fails both continuity checks. In-game checks and performance results are recorded separately by the smoke client; they do not certify every gameplay condition or GPU.

## Wind, snow and mist (v0.6)

- **Wind** (`weather/WindField`): a slowly wandering direction, a steady base from the *Wind* setting and gusts that swell faster than they fade; storms blow harder. It leans rain, drives snow sideways, pushes the sky clouds (`Atmos.yz` in the sky UBO) and drifts the arena mist. *Wind sound* is a low looped rush that follows the gusts and quietens indoors.
- **Snow mode**: client-only; wherever it would rain, it snows (`ClientLevel.getPrecipitationAt`), plus wind-blown flakes near the camera.
- **Rain & snow columns** (`weather/PrecipitationBuilder`): translucent grey rain, *Amount* thins whole columns, *Distance* sets the radius (4–20), *Clear space* keeps the air around you clear and *Denser in the distance* thickens the veil toward the horizon. Same draw call as vanilla.
- **Mist**: *Mist distance* is where the world disappears in rain/snow; *Sky through mist* lets the sky show overhead while the horizon stays misty.

## Custom Ground (PvP: IronArena)

The blocks you choose (iron by default, any list of blocks, or all blocks) are covered by a seamless material (`pvp/IronArena`, `pvp/ArenaFloorCache`, shaders `iron_arena.vsh/fsh`, one compiled variant per `pvp/ArenaStyle`). `ArenaFloorCache` scans loaded chunks for the chosen blocks; `IronArena` draws an overlay just above every exposed top and just outside every visible side face, so steps, pillars and platform edges carry the material too.

Styles:

- Dark water: rolling waves that mirror the sky at grazing angles, with rain rings.
- Cloud: a sea of soft billowing clouds under glass, generated in the shader from world coordinates (two decks at different depths, no tiles or seams) and coloured from the captured sky and fog colour, so a blue day gives white and blue clouds and a purple sky lilac ones.
- Mirror glass, Sakura water, Open sky, Frozen lake: as before.
- Gilded clouds: the cloud sea with thin glowing gold set into it every 32 blocks: a double ring with a meander band, and scroll clouds.
- Golden rings: dark violet veined glass; thin gold rings spread outward from under your feet and fade with distance.
- Lotus: lilac glass over large glass petals radiating from centres every 24 blocks, with iridescent edges, sparkles and a few small pale lotus flowers.
- Dunes: glossy red glass dunes with glowing crests and fine ripples; *Tint* recolours it.

Side faces: the shader takes the face from screen-space derivatives and works in that face's own plane (waves, parallax, patterns), so a pattern carries on down a side instead of stretching. Golden rings are measured in three dimensions and run unbroken over edges. The sky capture only holds the sky mirrored in a horizontal plane, so the reflection on a side face is an approximation (the view's heading with the reflected ray folded upward); rain rings and mirrored entities appear on tops only. Mist layers and *Arena fog* are unchanged.

## Surface memory

`surface/SurfaceMemory` keeps a fixed pool of decals (`textures/effect/decals.png`, vanilla's shadow pipeline, one draw call): exposed ground darkens as it gets wet and dries afterwards; flat ground fills temporary puddles that reflect the fog colour and ripple in the rain; snow settles and melts; players leave footprints in soft, wet or snowy ground (ripples on IronArena); hard landings crack the ground; explosions and lightning leave scorch marks with a cooling ember core. *Memory length* scales how long marks last.

Smoke shots 26–29 cover rain with puddles and a lightning scorch, snow in strong wind, and the arena by day and in rain at dusk, each with a throughput sample (600–1100 FPS at 1600x900 on an RTX 5070).
