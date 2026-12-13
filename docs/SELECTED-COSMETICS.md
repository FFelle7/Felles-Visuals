# Selected cosmetic additions

Implemented from the eight approved reference images on 2026-11-10. Each set has separate, selectable wings, headband and themed cape entries:

- Rose Quartz: dusty pink crystal veins and a diamond motif.
- Tidepool: teal caustics and a ripple motif.
- The Abyss: black/navy membranes, cyan edges, bioluminescent dots and a jellyfish cape.
- Thornrose: now only its red rose cape; the Thornrose wings and headband are retired.
- Bleeding Heart: dark red veins, a heart cape and restrained falling droplets.
- Ghost Orchid: charcoal, ivory veins, an orchid and drifting mist.
- Ember Petal: dark wine membranes and orange/red petals.
- Nightshade: near-black purple, violet edges and a nightshade flower.

Added later, the Black Velvet set (style id 23): Black Velvet wings and headband with the bundled `Black Velvet.png` image cape. The wings are near-black velvet with a faint pinstripe weave, one rose with stem and leaves embroidered in matte gold thread on each outer panel, a thin gold edging line and a gold ridge on the bones; the headband is black velvet between gold edge lines, tied with a gold rose, with a small four-point star near the tip of each tail. It has its own material in `cosmetic_surface.fsh` and is not part of the cape atlas.

The existing bat-wing geometry, bandana shape and cloth-cape renderer are retained. The new styles use fixed palettes. Cape artwork is stored in one 1280x1024 atlas; older style IDs retain their values and appearance. These are implementations aimed at the references, rather than pixel-identical reproductions of the concept renders.

## Standalone capes

- Crimson Comet.png: red comet on black.
- Black Velvet.png: restrained gold rose and trim on black; also the cape of the Black Velvet set.
- Redshift.png: a red light seam across a dark field.

Standalone artwork is 320x512. GIF timing and distinct decoded frames are checked, along with file size, decoded-memory and converted-texture bounds. Source files in the user's GIF folder are unchanged.

## Retired catalog entries

Solar Eclipse, Abyssal Jellyfish and Swedish Flag bundled capes; Portal Liquid, Portal Vortex and Portal Rift capes; Pocket Pond, Meteor Dino and Wide Eyed Kitten capes; Seraph and Thornrose wings; the Thornrose headband; Crown, Halo and Seraph Halo hats. The three bundled files are excluded from the built JAR. The normal Eclipse theme and Portal Starfield remain available.

Saved retired selections are disabled safely. User imports are preserved; explicitly importing a reserved retired filename creates a custom-named copy.

## Verification

`gradlew.bat build --offline` passed, including catalog/migration, cosmetics, asset, settings, hat-format and shader checks. The packaged JAR contains the shared atlas and the standalone capes still offered (Crimson Comet, Black Velvet, Redshift), and excludes every retired bundled cape.

All eight sets and six standalone capes were captured in the development Cosmetics Lab. Final set captures are `run-cosmetics/lab/out/final-*.png`; world captures are `world-*-day.png` and `world-*-night.png`. The final cape UV correction was checked after a fresh client restart. Lunar was not updated or tested for this addition.
