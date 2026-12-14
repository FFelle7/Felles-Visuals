# Cosmetics notes

I went back through the visible cosmetic sets and bundled capes in two passes. First I reworked Galaxy, Eclipse's bandana, Bloodmoon, and The Abyss while dropping five weak capes. Then I went through every set that was still sitting behind **Enable Imperfection** — Fire, Storm, Divine Gold, Prismatic, Celestial Diamond, Spectral Silver, Darkness, and Rose Quartz — rebuilt them properly so they could move back into the main list, and redid Black Velvet's bandana to match its cape.

![Updated Galaxy, Eclipse, Bloodmoon and The Abyss sets in the studio view](gallery/cosmetics-sets-rework.png)

## First pass: active sets

- **Galaxy:** Built this one from a redesign reference. The old version had two dotted orbit hoops and oversized white stars sitting over the back, and the cape picked up flat specular glare straight-on. It now uses its own wider arched wing shape (`COSMIC` in `WingSkeleton`) without the thumb claw, slimmer sculpted bones, darker dust lanes inside the spirals, a double violet border on the cape, and shorter swallowtail ribbons on the headband. Still recolourable from the wheel.
- **Eclipse:** Left the wings and cape alone and remade the bandana from scratch. The old band had two round chrome rails and an X-shaped wireframe around the head that had nothing to do with the dark sky on the rest of the set. Now it's dark navy cloth with faint clouds, thin silver borders, small flanking crescents, a flatter disc behind the moon, and dark silver-edged ribbons.
- **Bloodmoon:** Dropped the vertical stripe drips on the cape and replaced them with an eclipsed crimson moon sitting over dark clouds and branching veins. Cut the five tall leading-edge spikes down to three shorter swept-back barbs, darkened the bones so the membrane carries the red, toned down the bright edge strips, put a dark metal bezel around the headband gem, and kept the falling drops smaller so they fade near the wings instead of trailing past the legs.
- **The Abyss:** Kept the jellyfish cape as-is since it already looked right. The wings used to read as plain black triangles, and the headband reused the same default diamond as the other sets. Added a cyan glow along the lower wing hem with faint rippling filaments and moving bone dots to tie into the cape, and swapped the headband diamond for a round glowing clasp with cyan-tipped ribbons.
- **Left as-is:** Ghost Orchid, Nightshade, and the standalone Thornrose cape were left untouched.

![Close-up of the old and new Eclipse bandanas next to the updated Bloodmoon and Abyss bandanas](gallery/cosmetics-bandanas.png)

## Second pass: promoting the eight hidden sets and Black Velvet's bandana

![Reworked Fire, Storm, Divine Gold, Prismatic, Celestial Diamond, Spectral Silver, Darkness and Rose Quartz sets](gallery/cosmetics-promoted-sets.png)

- **Fire:** Swapped the flat orange noise for dark obsidian plates split by glowing magma seams on the wings, a rising hearth flame up the center of the cape, flickering flame plumes along the upper wing edges, and a cracked-ember headband. Recolours from the wheel without muddying the darks.
- **Storm:** Dark storm-cloud base with a branching bolt down the cape and forked lightning running through the wings, subtle rain sheen, small blue-white arcs hopping along the top rim of the wings, and a matching cloud-and-spark headband. Also tested with custom recolouring.
- **Divine Gold:** Deep dark-bronze filigree and hammered gold trim with a golden compass-star sigil on the cape, warm gold foil membranes, clean rim light, and a slim gold-trimmed headband with diamond-tipped tails.
- **Prismatic:** Replaced the saturated rainbow wash with dark crystal facets and a central floating diamond casting a tight spectral beam down the cape, stained-glass faceted wings, and a prism-gemmed headband.
- **Celestial Diamond:** Deep navy starfield cloak with a sharp faceted diamond centerpiece inside thin rings, icy faceted sapphire wings with drifting pale glints, and a faceted blue-silver headband.
- **Spectral Silver:** Dark mercury-smoke cape with a crisp silver four-point star and crescent crest, brushed silver-grey wings with soft mist wisps, and a silver crescent-and-star headband.
- **Darkness:** Matte black cloth with a cold pale-rimmed void eclipse on the cape, subtle starlight dust, dark wings with clean rim highlights, and a plain ring clasp on the headband so the silhouette stays restrained.
- **Rose Quartz:** Translucent blush-pink quartz crossed by bright mineral veins across both wings and cape, a small quartz crystal badge at the collar, gentle pale sparkles, and a matching quartz-veined headband.
- **Black Velvet (bandana only):** Left the wings and `Black Velvet.png` cape alone. Replaced the oversized yellow rose on the headband with a smaller black-velvet cameo holding an antique-gold rose, flanked by embroidered gold leaves, thin gold piping, and slim swallowtail ribbons with hollow diamonds.

![Black Velvet bandana before and after next to the full set](gallery/cosmetics-velvet-bandana.png)

## Hidden and removed entries

- **Graduated out of `Enable Imperfection`:** All eight full sets (`FIRE`, `STORM`, `DIVINE_GOLD`, `PRISMATIC`, `CELESTIAL_DIAMOND`, `SPECTRAL_SILVER`, `DARKNESS`, `ROSE_QUARTZ`) are back in the main cosmetics list (`CosmeticCatalog.IMPERFECT_SETS` is now empty). Only `BLEEDING_HEART` wings, three hats (`builtin:straw`, `builtin:horns_silver`, `builtin:horns_gold`), and two bundled capes (`Gilded Oath.png`, `Verdant Plain.png`) remain behind **Enable Imperfection**.
- **Removed bundled capes:** `Duskwatch.png`, `Fallen King.gif`, `Dune Lantern.gif`, `Soul Sand Moon.png`, and `Wisp Ring.gif` were removed from the mod resources (including the Discord build) and added to `RETIRED_CAPE_STEMS`. Old saves that had one of those equipped turn the cape off cleanly on load. User-imported capes with `(custom)` names stay untouched.

Previously retired entries remain retired: Solar Eclipse, Abyssal Jellyfish, Swedish Flag, Pocket Pond, Meteor Dino, Wide Eyed Kitten, Crimson Comet, Redshift, Lara Croft, Nevermore, Pale Eclipse, Runic Veil, and Verdant Oath capes; Portal Liquid, Portal Vortex, Portal Rift, Portal Starfield, Bleeding Heart, Sakura, Neon, Aurora, Tidepool, and Ember Petal themes; Seraph and Thornrose wings; Thornrose headband; Crown, Halo, and Seraph Halo hats.

## Checks

Ran `.\gradlew.bat build --offline`. All 41 tasks passed, including `cosmeticsTest`, `skyShaderCompileTest` (SPIR-V compile via `shaderc`), `cosmeticCatalogTest`, `cosmeticColorTest`, `selectedCapeAssetsTest`, and `soundEqTest`.

Visual checks ran in the Cosmetics Lab (`runCosmeticsLabClient`) across studio shots for all nine updates, bandana close-ups, cyan/violet recolour tests on Fire and Storm, and third-person dusk world captures.
