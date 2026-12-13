# Round 2: skies, cosmetics and modules

This pass continues the existing sky/cosmetics work and completes the module and menu changes. Builds stay in `build/libs`; nothing is copied to Lunar automatically.

## In the hub

- **Custom Ground** retains the saved module id `pvp`. Its Blocks picker supports multiple blocks and Every solid floor. Mist, Waves, Tint, Tint strength, Reflection strength and Reflect players and mobs apply live. Petal amount zero disables petals. Entity reflections can still serve rain puddles when ground entity reflections are off.
- **Interface → Open lab** adds custom glass and accent colours, a rainbow accent, panel outlines and shadows, menu dimming, hotbar scale/gap/lift, animation speeds and tooltip accent edges. The old Floating setting migrates to lift height; an explicit saved height takes precedence.
- **Settings → Appearance** controls the hub and lab window background, transparency, blur, accent, corners, size, outline and opening fade. Reset look restores defaults. Stored separately in `config/fellesvisuals/hub-look.json`.
- Cosmetic categories have Hide/Show controls in the library and switches in Settings. Hidden categories stop being worn as well as disappearing from the library.

Custom Models was removed in a later cleanup.

## Skies and cosmetics

The title screen offers Nebula, Eclipse, Singularity and Sakura. Retired themes fall back to Nebula. Cosmic, Galaxy, Nebula, Caustics, Lightning, Eclipse and Singularity stay at night even at world noon. Aether is removed; saved Aether skies fall back to Natural.

Natural includes the deeper gradient, cirrus, sunset colours and rainbows. Normal clouds use rounded cube shapes. Norrland uses altitude-sampled aurora curtains; sampling is filtered across altitude intervals and screen pixels to avoid static grain and horizontal shell bands.

The player aura uses one shell with a six-part posed silhouette field. Bloodmoon has arteries, thorns and falling drops; Darkness has a black surface, fine rim, inward stars and dark smoke. The Sakura cape uses dusk glow, blossom clusters and petals without a moon.

## Verification

Focused persistence tests:

```powershell
.\gradlew.bat settingsTest customGroundSettingsTest uiSettingsTest hubLookTest cosmeticsTest skyShaderCompileTest --offline
.\gradlew.bat build --offline
```

Development visual checks:

```powershell
$env:SKY_SHOTS='cubes-(noon|golden|night)|natural-(noon-sunward|sunset-clear|rainbow)|norrland-(north|overhead|wide)|nebula|nightonly-noon'
.\gradlew.bat skyPreview --offline '-PpreviewArgs=build/sky-round2'
.\gradlew.bat runSmokeClient --offline -PsmokeOnly=menu
```

The final run also enables player/mob reflections before subsequent reloads and rejects OpenGL invalid-operation diagnostics. The arena sky texture keeps a stable view across resource reloads so queued floor draws cannot sample a deleted texture. Verification report: `run-sky/fellesvisuals-smoke-1794307003807.txt`; build output: `build/round2-verified-build.log`.

Cosmetics were inspected in the development Cosmetics Lab by day and night, plus the Sakura cape in studio. Screenshots are under `run-cosmetics/lab/out/round2-*`. Menu and world checks use the development client with Sodium. Lunar runtime compatibility and extreme aura occlusion against nearby walls remain separate checks.
