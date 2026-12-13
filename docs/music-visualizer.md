# FellesVisuals music visualizer

The music feature is integrated with the sky renderer in **FellesVisuals 0.5.0**, for Fabric / Minecraft 26.3. The separate `Felles-Visuals-music` source folder is preserved.

## Controls

- **M** opens the music menu; rebind it in Minecraft Controls under FellesVisuals Music.
- **K** opens the sky menu. The music menu also has a Sky settings button.
- `/fellesvisuals music` opens the music menu.
- `/fellesvisuals music status` prints detection and timing diagnostics.

Enable music detection, then play music in a desktop or browser player that publishes Windows media sessions. FellesVisuals visualizes the existing player; it does not play audio itself.

## Visuals

- Handwritten 3D lyrics, softly lit white / pale lavender with a subtle drop shadow (an optional faint halo lights only the word being sung). Float, Kinetic and Slow fade motion presets; none spins, bounces, zooms or moves words toward the camera.
- **Three visibility levels.** The active line is fully visible. When it ends it settles to about 30% and stays as the previous line, then dissolves slowly after a musical pause, a long hold, or when its lane is needed. The upcoming line rests almost invisible (Ambient: invisible) and begins its entrance about 0.65 s before it is sung. On word-timed lines every word of the active line stays readable; the word being sung brightens, lifts slightly and takes a lavender tint.
- **One composition area.** Lines share a stage above the crosshair and, where the view allows, above the horizon. Consecutive lines alternate between an upper and a lower lane with a loose horizontal stagger, so the active line never overlaps the previous one and is always found in the same area. New lines join the stage while it is comfortably in view; turning away, looking far up or walking into it starts a fresh stage ahead.
- **Words occupy the world.** Each line keeps a fixed world position from preview to dissolve; walking or turning shifts the perspective. Words sit at gently varying depths, long lines curve slightly, and the text plane is turned a few degrees so one end sits nearer.
- **Modes.** *Ambient* keeps lyrics smaller, fainter and higher (never near the screen centre), with flatter depth and calmer motion, for PvP. *Cinematic* (default) uses the full stage: larger lettering, stronger depth, longer fades.
- **Music reaction** (on by default) only shapes lettering size, eased over more than a second: quiet passages letter smaller (down to 90%), powerful passages slightly larger (up to 108%, plus at most 3.5% controlled expansion while a powerful line is held). Without True Cinema it is estimated from lyric timing density relative to the song (and exclaimed or capitalised lines); when True Cinema's audio analysis is running with confidence, measured audio energy is used. Instrumental gaps read as quiet and dissolve the previous line. It never pulses on beats.
- **Reduce motion** (shared with True Cinema) makes world lyrics static and fade-only, whether or not True Cinema is on.
- **Prefer sky lyrics** is on by default. When you aim mostly at the sky, a new stage is placed 64 blocks away instead of eight; a camera pitch and FOV estimate determines whether roughly 70% of the view is above the horizon. It does not measure terrain or sky pixels. **Lyrics only in the sky** composes every stage as if looking up. **Place lyrics ahead** starts a fresh stage from the music menu.
- **World lyrics** can be turned off independently: lyric lookup and the HUD caption keep working without any world text (also suppresses True Cinema's world words).
- A slim top-center pill shows the active lyric line with its sung timing group lit in white, small artwork and elapsed time; a track title (no active line) is shown muted. The HUD and the world lyrics use the same clock and timeline, so they always show the same active line. **Auto-hide HUD** fades the bar out while world lyrics show a line (and through short gaps between lines). Corner HUD layouts remain available.
- Font, colors, glow, text scale, opacity, animation speed/intensity, vertical placement, next-line preview and timing offset are configurable.
- A title/artist card appears when a track starts, including when timed lyrics are unavailable.

The lyric glow uses layered glyphs and works without a shader pack. The small HUD status bars indicate playback state; they do not measure audio frequencies or volume. The music box has been removed.

The handwritten font is Caveat, bundled with its SIL Open Font License at `src/main/resources/licenses/Caveat-OFL.txt`.

## Detection and timing

Windows 10 1809+ / Windows 11 media detection uses GSMTC through Minecraft's bundled JNA/WinRT libraries. Source selection supports Automatic, Spotify, Web player and Other apps. Web players are exposed by browser, so Windows decides which tab supplies metadata. Other operating systems report that detection is unsupported and stay idle.

A dedicated serialized worker reads media sessions. Renderers consume immutable playback snapshots. Pause, seek and track changes update the playback clock; generation checks discard obsolete work. Native objects are released on the same worker that uses them.

Lyrics are fetched from LRCLIB at runtime, matched against title, artist and duration, then cached under `config/fellesvisuals/lyrics-cache/`. The mod ships no song lyrics. Requests are throttled and use bounded response reads with timeouts. Artwork is size-checked before decoding.

Actual word timing comes from enhanced LRC tags or LRCLIB `lyricsfile` word timestamps. Line-only lyrics are labeled as line timing and use a presentation cascade. Plain lyrics are never assigned invented timestamps. When a player has no usable position, lyrics are hidden; a locally estimated clock is used only when the song was observed starting.

The music config is `config/fellesvisuals-music.json`. Invalid entries fall back to defaults. Old configs retain their choices and gain the new lyric settings (`worldLyrics`, `lyricsMode`, `lyricsReactive`, `hudAutoHide`) at their defaults; Reset defaults selects the new handwritten font and top-center HUD.

## Development checks

```powershell
.\gradlew.bat musicTest             # 23 regression groups, including lyric visibility levels and music reaction
.\gradlew.bat musicSafetyTest       # 4 groups: lifecycle, image limits, bounded HTTP
.\gradlew.bat musicWorldAnchorTest  # Fixed placement, composition area bounds, lanes, stage reuse and word depth
.\gradlew.bat check build           # Sky tests, shader compilation, both music harnesses, JAR
.\gradlew.bat musicProbe -PprobeArgs=20
.\gradlew.bat runMusicSmokeClient   # Minecraft world, controlled timed lyrics, screenshots and the music menu (K opens the FellesVisuals hub)
```

The smoke client is development-only and is excluded from the distributable JAR. It uses `run-music/` to keep its logs, options and worlds separate from sky development. It captures animation presets, title card, pause state and the menu opened through the production M binding. Three additional captures preserve the same lyric snapshot while turning and translating the camera, to check the fixed world placement. It restores its config and client-option overrides when it exits.

## Verification boundaries

The 0.4.0 build passes the sky, music, safety and world-placement checks. Placement math includes 1,728 projected-corner checks across FOVs and aspect ratios. Eleven Minecraft captures exercise the current Cosmic/REAL sky together with the lyric styles, pause state, music settings menu. The same immutable lyric snapshot stays in place while the camera turns 25 degrees and the player moves two blocks. Matched upward-view captures check the sky preference on and off. The Windows probe connects to media sessions on this machine.

Real Spotify / YouTube Music / SoundCloud playback has not yet been observed end to end in the merged Minecraft client. Accurate sync depends on the player's published timeline and available lyric data. Iris/Sodium compatibility has not been tested. Lyrics render through terrain for readability, while retaining their fixed world transform.

For live validation, play a song and check the diagnostic command: position should advance, pause should freeze it, and seeking should jump to the corresponding line. Then adjust Timing offset if that player consistently runs early or late.
