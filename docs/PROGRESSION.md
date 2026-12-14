# From sky studies to a playable scene

## Comparing the horizon

![Earlier and revised skies laid out in strips at several times of day](gallery/skies-old-vs-new.png)

This is the old and new sky comparison sheet from development. Follow the cloud bank on the left through the rows. The difference is easiest to see at sunset, where the underside picks up the colour of the horizon. The narrow strips make it easier to compare the light across the whole sky.

![Golden light breaking through the cloud layer](gallery/natural-golden-sunward.png)

The sky study above strips the view down to a flat horizon. The garden below puts bright clouds, dark tree trunks and a second copy of the sky in the floor in the same frame.

## Getting the reflection to read

| Borealis | Kintsugi |
| --- | --- |
| ![Blue and green bands sweep over the ground](gallery/borealis-hud.png) | ![The gold seams meet at the edge of a reflected roof](gallery/kintsugi-hud.png) |

A floor can use a horizontally mirrored view of the sky. A vertical block face needs a different reflection direction. The [ground implementation notes](SKY.md) describe the compromise. The material pattern follows each face, while side reflections approximate the sky and only top faces show reflected entities and rain rings.

| Dry | Detailed rain |
| --- | --- |
| ![The gate reflected at sunset](gallery/autumn-hud.png) | ![The same gate in rain](gallery/garden-rain.png) |

## Checking the controls in context

| Dusk | Night |
| --- | --- |
| ![Interface preview at dusk](gallery/lab.png) | ![Interface preview at night](gallery/lab-night.png) |

The two backgrounds make it easy to check whether the health bar and item slots still separate from the scenery. The [layout editor](gallery/editor.png) handles placement independently of the style.

## Checking motion

| Glide | Cinematic |
| --- | --- |
| ![Lighter streaks on the gate](gallery/garden-pan.png) | ![Longer streaks on the leaves and gate](gallery/garden-cine.png) |

Both captures use a 100°/s turn. Compare the vertical posts with the leaves near the edges. The [night course](gallery/course.png) is useful for a second check against small, bright targets.

![Three wing designs viewed from behind at night](gallery/cosmetics-new-wings-night.png)

The same contrast problem turns up on a moving character. Here the lit edges have to carry the silhouette against a dark background. For the cost of animating cloth in the cosmetics menu, see the [CPU measurements](../benchmarks/README.md).

## Cleaning up the active cosmetic sets

![Updated Galaxy, Eclipse, Bloodmoon and The Abyss sets](gallery/cosmetics-sets-rework.png)

Looking at the cosmetics again later, parts of them felt busy or bolted on. Galaxy had wide orbit rings floating past the shoulders, Eclipse's headband looked like a metal truss strapped over dark moon wings, Bloodmoon's cape had stiff vertical stripes, and Abyss's wings were almost flat black next to its jellyfish cape.

| Galaxy before | Galaxy after |
| --- | --- |
| ![Old Galaxy set with orbiting rings](gallery/cosmetics-galaxy-before.png) | ![Reworked Galaxy set with arched wings and double cape border](gallery/cosmetics-galaxy-after.png) |

![Bandana close-ups showing old vs new Eclipse alongside Bloodmoon and The Abyss](gallery/cosmetics-bandanas.png)

Galaxy got a wider wing arch without the thumb claw and darker spiral contrast; Eclipse got a new dark-cloth bandana; Bloodmoon traded its vertical drips for an eclipsed red moon and shorter barbs; Abyss kept its cape and picked up a matching cyan lower glow and round clasp. Five bundled capes (`Duskwatch`, `Fallen King`, `Dune Lantern`, `Soul Sand Moon`, `Wisp Ring`) were removed.

## Bringing the hidden sets back

![Reworked Fire, Storm, Divine Gold, Prismatic, Celestial Diamond, Spectral Silver, Darkness and Rose Quartz sets](gallery/cosmetics-promoted-sets.png)

After that pass, the eight sets still sitting behind **Enable Imperfection** — Fire, Storm, Divine Gold, Prismatic, Celestial Diamond, Spectral Silver, Darkness, and Rose Quartz — were rebuilt to the same bar and moved back into the main cosmetics menu, alongside a tighter cameo-and-leaves bandana for Black Velvet. Details and before/after shots are in the [cosmetics notes](SELECTED-COSMETICS.md).

A lightweight **Sound Equalizer** page also joined the hub (ported from FellesAudio over OpenAL Soft EFX), keeping presets, bass boost, treble, preamp, and limiter front and center while tucking the 10-band sliders behind a toggle.

[Back to the project](../README.md)
