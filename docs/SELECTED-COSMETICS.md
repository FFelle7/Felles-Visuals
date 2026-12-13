# Cosmetics notes

I went back through the visible cosmetic sets and bundled capes after realising a few of them looked noisy or pasted together. Four sets got worked on, Storm moved behind the imperfect toggle, and five capes came out of the built-in list.

![Updated Galaxy, Eclipse, Bloodmoon and The Abyss sets in the studio view](gallery/cosmetics-sets-rework.png)

## What changed in the sets

- **Galaxy:** Built this one from a redesign reference. The old version had two dotted orbit hoops and oversized white stars sitting over the back, and the cape picked up flat specular glare straight-on. It now uses its own wider arched wing shape (`COSMIC` in `WingSkeleton`) without the thumb claw, slimmer sculpted bones, darker dust lanes inside the spirals, a double violet border on the cape, and shorter swallowtail ribbons on the headband. Still recolourable from the wheel.
- **Eclipse:** Left the wings and cape alone and remade the bandana from scratch. The old band had two round chrome rails and an X-shaped wireframe around the head that had nothing to do with the dark sky on the rest of the set. Now it's dark navy cloth with faint clouds, thin silver borders, small flanking crescents, a flatter disc behind the moon, and dark silver-edged ribbons.
- **Bloodmoon:** Dropped the vertical stripe drips on the cape and replaced them with an eclipsed crimson moon sitting over dark clouds and branching veins. Cut the five tall leading-edge spikes down to three shorter swept-back barbs, darkened the bones so the membrane carries the red, toned down the bright edge strips, put a dark metal bezel around the headband gem, and kept the falling drops smaller so they fade near the wings instead of trailing past the legs.
- **The Abyss:** Kept the jellyfish cape as-is since it already looked right. The wings used to read as plain black triangles, and the headband reused the same default diamond as the other sets. Added a cyan glow along the lower wing hem with faint rippling filaments and moving bone dots to tie into the cape, and swapped the headband diamond for a round glowing clasp with cyan-tipped ribbons.
- **Left as-is:** Ghost Orchid, Nightshade, Black Velvet (with its bundled `Black Velvet.png` cape), and the standalone Thornrose cape were left untouched.

![Close-up of the old and new Eclipse bandanas next to the updated Bloodmoon and Abyss bandanas](gallery/cosmetics-bandanas.png)

## Hidden and removed entries

- **Moved to `Enable Imperfection`:** `STORM` is now in `CosmeticCatalog.IMPERFECT_SETS` alongside Fire, Prismatic, Darkness, Rose Quartz, Divine Gold, Spectral Silver, and Celestial Diamond. Turning **Enable Imperfection** on in Settings brings it back without losing saved colour picks.
- **Removed bundled capes:** `Duskwatch.png`, `Fallen King.gif`, `Dune Lantern.gif`, `Soul Sand Moon.png`, and `Wisp Ring.gif` were removed from the mod resources (including the Discord build) and added to `RETIRED_CAPE_STEMS`. Old saves that had one of those equipped turn the cape off cleanly on load. User-imported capes with `(custom)` names stay untouched.

Previously retired entries remain retired: Solar Eclipse, Abyssal Jellyfish, Swedish Flag, Pocket Pond, Meteor Dino, Wide Eyed Kitten, Crimson Comet, Redshift, Lara Croft, Nevermore, Pale Eclipse, Runic Veil, and Verdant Oath capes; Portal Liquid, Portal Vortex, Portal Rift, Portal Starfield, Bleeding Heart, Sakura, Neon, Aurora, Tidepool, and Ember Petal themes; Seraph and Thornrose wings; Thornrose headband; Crown, Halo, and Seraph Halo hats.

## Checks

Ran `.\gradlew.bat build --offline`. All 40 tasks passed, including `cosmeticsTest` (120 flap frames checked on the new `COSMIC` wing shape), `skyShaderCompileTest` (SPIR-V compile via `shaderc`), `cosmeticCatalogTest`, `cosmeticColorTest`, and `selectedCapeAssetsTest`. Checked both built JARs (`FellesVisuals-0.13.0.jar` at 18.58 MB and `FellesVisuals-0.13.0-discord.jar` at 14.94 MB) to confirm none of the five removed capes are packaged.

Visual checks ran in the Cosmetics Lab (`runCosmeticsLabClient`) across studio views, bandana close-ups, dusk and night third-person shots, a cyan recolour check on Galaxy, and the live Cosmetics hub screen.
