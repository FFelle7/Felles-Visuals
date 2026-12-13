# Custom UI Lab

Open **Interface & HUD** from the hub (K by default). Interface styles and HUD themes can be mixed freely.

- **Interface styles** cover the hotbar, tooltips, buttons, menus, containers and status bars. The three
  Vanilla styles use Minecraft's textures, including resource packs. The other nine use glass. Each style
  remembers your edits. Hover a card in UI Lab, then switch between **Dusk** and **Night** to check contrast
  with your own inventory. Use **Glass sheen** to adjust the reflected accent colour.
- **HUD widgets** can follow the HUD theme or keep individual settings. Press **Right Ctrl** to open the editor.
  Save your current layout under **Profiles** before loading **Field**, which replaces the widget list with
  a compass, local weather and wind, location and a four-second speed graph. To keep an existing layout, use
  **+ Add** for individual widgets. Choose **Theme** to match the interface.
- **Borealis** pairs midnight glass with a turquoise highlight. **Kintsugi** uses warm charcoal and gold.
  The matching floor finishes are available under **Custom Ground**. Enable the module and use **Choose blocks**
  to select the surfaces you want to change.

The active HUD lives in `config/fellesvisuals/hud.json`. Saved profiles live in `config/fellesvisuals/hud-profiles/`.

## How the HUD stays cheap

- Data is sampled once a client tick (`HudData`), clicks, hits, totem pops and server time arrive as events.
- Text is rebuilt only when the values it shows change (`HudWidgetView.refresh`); a frame only draws.
- Drawing uses vanilla `GuiGraphicsExtractor`; no extra rendering backend.
- With no widgets and every "Vanilla" switch off, nothing is sampled or drawn.

## Audit against "Famous Minecraft PvP Custom UIs and Optimization Blueprint" (2026-12-08)

The research was pasted into the 2026-12-08 Antigravity session; it is not a file in this repository.

| Recommendation | State | Where |
| --- | --- | --- |
| Cached text, dirty flags, primitive colours | Done | `HudWidgetView` |
| Ring buffers for CPS; event-driven inventory/combat data | Done | `HudData`, `HudClickMixin`, `HudPacketMixin` |
| HEAD cancellation of replaced vanilla elements | Done (effects, scoreboard, boss bars; status bars existed) | `HudOverlayMixin`, `HudStatusBarsMixin` |
| Editor key, live updates | Done (Right Control; Right Shift is Lunar's) | `FellesVisualsClient` |
| Scroll resize, arrow nudge, snap to grid lines/centre/neighbours | Done (Snap button or G: off, edges and widgets, plus an 8 or 16 px grid) | `HudEditorScreen`, `HudLayout.grid` |
| Anchors, resolution-independent scale, inward growth | Done | `HudLayout` |
| Lock, per-box hide button, hide-all key, click-outside closes | Done (hide-all key is unbound by default) | editor, `hud_hide` |
| Reusable colour themes | Twelve starting looks with per-theme and per-widget colours | `HudProfile.theme`, `HudStyleScreen` |
| `{variable}` text, conditions, hex colours, "add your own" | Done | `HudTemplate` |
| Conditional visibility (combat, sneaking, thresholds) | Done | widget "Show" rule, `{if}`, Low warnings |
| Profiles as files and clipboard strings | Done (delete, paging, undo of a load; an unreadable file is kept aside) | `HudProfile.share`, `HudRuntime` |
| Keystrokes, CPS, combo, reach, ping, TPS, speed, compass | Done (shows your bound keys; optional sneak and sprint) | widget catalogue |
| Inventory preview and free slots | Done | Inventory widget, `{free}` |
| Totem/pearl/gapple/arrow/crystal counters, armour durability, effect timers, target HUD, totem pops | Done | widget catalogue, `HudEffects` |
| Hitbox-reactive crosshair | Done (off by default) | `HudEffects.crosshair` |
| Transparent containers | Done | `UiSettings.containerOpacity`, `containerSlots` |
| Avoid doubles with other HUD mods | Partly: widgets start empty, a Lunar note in the editor, Status Effect Timer and dynamic-crosshair mods detected. Lunar's own mods cannot be detected | editor, `HudEffects` |
| Mod Menu entry | Done (optional; nothing requires Mod Menu) | `ModMenuEntry` |
| Dual Kawase blur behind widgets | Not done: needs a screen-copy pass every frame; no measurement justifies its GPU cost | |
| NanoVG / Skia backend | Not done on purpose (the research itself finds no benchmark for it) | |
| Resizable custom scoreboard | Done: a Scoreboard widget with every look setting replaces the sidebar | `HudWidgetView.scoreboard` |
| Crosshair shapes and brackets; hit markers, TNT timers, team markers | Done, all off by default (editor, Combat). They use only what the client already knows; check a server's rules before relying on them | `HudCrosshair`, `HudEffects`, `HudTntTimerMixin`, `HudNameMarkerMixin` |

## Testing

`.\gradlew.bat hudTest` covers the format, layout, snapping, crosshair shapes and profile sharing. In the Cosmetics Lab:
`widgets preset PvP`, `widgets theme Neon`, `widgets vanilla crosshairStyle CIRCLE`, `hit`, `screen hudeditor`, `click x y`.
