# Natural cloth and local weather

Open the FellesVisuals hub with its configured key (K by default) or `/fellesvisuals`.

## Cloth

Cosmetics includes **Natural cloth**, a preset with a firm shoulder attachment and softer lower folds.
Starts, stops, crouching, jumping, falling and landing feed shoulder acceleration into a fixed-step cloth
simulation. Turning uses angular velocity rather than a kick per rendered frame. Small breezes remain
effective. Teleports, changed worlds and reused entities reset momentum.

The existing **Cloth sway** remains the overall response multiplier. Independent controls are:

- **Fabric weight:** how strongly the fabric hangs and resists airflow.
- **Stiffness:** resistance to bending, with less resistance toward the lower edge.
- **Damping:** how quickly motion settles.
- **Turn response:** sideways follow-through from body rotation.
- **Movement response:** movement drag and start/stop/jump/landing inertia.
- **Wind response:** wind independently of the player's movement.

The cloth switch applies to capes in your own view; custom cape artwork is still client-only.

## Snow and rain

Open **Clouds & Weather** to preview all six local weather modes. **World** follows the server.
Picking a weather card leaves your chosen sky and time of day alone.

**Detailed rain** varies the width, length and speed of drops and fades them to a fine veil in the distance.
**Rain bands** sets the contrast between passing showers and lighter patches. Set it to zero for even rainfall.
Wind moves the bands and tilts streaks in the same direction. **Misty storm** also switches the sky to
Overcast and lowers the visibility range.

**Snow drift** works independently of detailed rain. At zero, Minecraft handles snow movement. Increasing it
lets wind and gusts carry the flakes while keeping the snow texture, lighting and exposed column limits.
**Whiteout** combines a blizzard with mist, a stronger cloud deck and high drift. To restore a preset's
previous values, switch it back off before leaving the page.

## Wet ground

Exposed ground wets gradually. Shallow puddles reflect the procedural sky and keep the block beneath visible.
The reflection falls back to the fog colour when the sky is unavailable. Adjust coverage, reflection,
roughness, ripples and drying time independently. Raindrops make paired rings on puddles and reflective
custom floors. Snowfall leaves the floor free of rain rings.

## Verification

Run the focused checks from the project directory.

```powershell
.\gradlew.bat --offline clothDynamicsTest weatherTest blizzardTest surfaceWeatherTest clothWeatherSettingsTest skyShaderCompileTest
.\gradlew.bat --offline check build
```

For a visual check on the current build, run `.\gradlew.bat --offline -PvisualReview runCosmeticsLabClient`.
This uses a temporary world in `build/visual-review/`. After the lab reports ready, put one command per
line in `build/visual-review/lab/commands.txt`. The lab consumes the file and writes captures to the
adjacent `out/` directory. For example, this sequence compares rain and wind-driven snow.

```text
mode first
set enabled true
set style OVERCAST
set premiumPrecipitation true
set weather RAIN
set rainBands 0.9
wait 100
shot rain
set snowDrift 0.88
set weather BLIZZARD
wait 100
shot blizzard
quit
```

### Verified build 0.10.0

The final offline `check build runClothWeatherSmokeClient` run completed successfully. The dedicated
world captured 16 production-rendering cases, including overhead snowfall, shelter, settled snow,
cape movement, storm clouds, wet material on/off, and both settings pages. Representative full-size
captures were visually inspected; the first pass exposed sparse snow startup and a remaining cloud
fade, which were corrected before the final run. Code review findings were addressed.

- Runtime assertions: `build/cloth-weather-validation/runtime-1793024046877.txt`.
- Build and runtime log: `build/cloth-weather-final-validation.log`.
- Artifact metadata/hash and verification limits: `build/cloth-weather-validation/manifest.json`.
- Packaged mod: `build/libs/FellesVisuals-0.10.0.jar`; development smoke classes are excluded.

The active Lunar installation was not replaced or restarted. This verification used the isolated
development profile, and did not interrupt the separately running agent.
