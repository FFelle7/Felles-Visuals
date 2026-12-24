package dev.felle.visuals.ui;

import dev.felle.visuals.cosmetics.SkyCollection;

import dev.felle.visuals.cosmetics.FounderEffects;

import dev.felle.visuals.cosmetics.BackGear;
import dev.felle.visuals.cosmetics.CosmeticCategory;
import dev.felle.visuals.cosmetics.CosmeticCatalog;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.AuraRenderer;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.CosmeticStyle;
import dev.felle.visuals.cosmetics.NameBadges;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.Hats;
import dev.felle.visuals.portal.PortalSettings;
import dev.felle.visuals.portal.Portals;
import dev.felle.visuals.killlab.DeathMotion;
import dev.felle.visuals.ui.control.ColorWheelControl;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;

/**
 * The cosmetics library: a grid of tiles, one per wings, headband or cape. Each tile shows its name and a live
 * preview on the player. One item per slot is worn: wings, a headband, a hat and a cape can all be worn together.
 * Colourable tiles show a colour dot at their top right; right-click the tile to open the colour wheel.
 */
final class CosmeticsLibrary {
    private static final float GAP = 6, HEADER = 16, POPUP_PAD = 8, PROP_H = 22;
    private static final List<String> RECOLOURABLE = List.of("SOLID", "FIRE", "GALAXY", "STORM", "NEON",
            "PORTAL_STARFIELD");
    private static final List<String> WIDE_WINGS = List.of("AURORA", "NEON", "GALAXY");
    private static final float HIDE_WIDTH = 26f;

    enum Kind { SET, WINGS, HEADBAND, HAT, AURA, THEME_CAPE, BUILTIN_CAPE, CUSTOM_CAPE, SHIELD, BACK_WEAPON, BADGE }

    enum Filter {
        CAPES("Capes"), WINGS("Wings"), BACK("Back"), HATS("Headwear"), AURAS("Auras"), BADGES("Badges"), SETS("Sets"), ALL("All"), CLOTH("Cloth"), TOOLS("Tools");

        final String label;
        Filter(String label) { this.label = label; }

        boolean matches(Entry entry) {
            return switch (this) {
                case ALL -> true;
                case CAPES -> entry.cape();
                case WINGS -> entry.kind() == Kind.WINGS;
                case BACK -> entry.gear();
                case HATS -> entry.kind() == Kind.HAT || entry.kind() == Kind.HEADBAND;
                case AURAS -> entry.kind() == Kind.AURA;
                case BADGES -> entry.kind() == Kind.BADGE;
                case SETS -> entry.kind() == Kind.SET;
                case CLOTH, TOOLS -> false;
            };
        }

        boolean catalog() { return this != CLOTH && this != TOOLS; }

        boolean includesSlot(CosmeticCategory slot) {
            return switch (this) {
                case CAPES -> slot == CosmeticCategory.CAPE;
                case WINGS -> slot == CosmeticCategory.WINGS;
                case BACK -> slot == CosmeticCategory.SHIELD || slot == CosmeticCategory.BACK_WEAPON;
                case HATS -> slot == CosmeticCategory.HAT || slot == CosmeticCategory.HEADBAND;
                case AURAS -> slot == CosmeticCategory.AURA;
                case ALL -> true;
                default -> false;
            };
        }

        boolean showsSection(String title) {
            return switch (this) {
                case ALL -> true;
                case TOOLS -> title.equals("Visibility") || title.equals("Cape tools") || title.equals("Hats");
                case CLOTH -> title.equals("Cloth");
                case AURAS -> title.equals("Player aura") || title.equals("Auras");
                case HATS -> title.equals("Hats");
                default -> false;
            };
        }
    }

    enum CapeSource {
        ALL("All", null), STYLES("Styles", Kind.THEME_CAPE), INCLUDED("Included", Kind.BUILTIN_CAPE),
        CUSTOM("Custom", Kind.CUSTOM_CAPE);
        final String label;
        final Kind kind;
        CapeSource(String label, Kind kind) { this.label = label; this.kind = kind; }
    }

    private static CosmeticCategory category(Kind kind) {
        return switch (kind) {
            // Badges have no slot of their own to hide: taking the worn one off does the same.
            case SET, BADGE -> null;
            case WINGS -> CosmeticCategory.WINGS;
            case HEADBAND -> CosmeticCategory.HEADBAND;
            case HAT -> CosmeticCategory.HAT;
            case AURA -> CosmeticCategory.AURA;
            case THEME_CAPE, BUILTIN_CAPE, CUSTOM_CAPE -> CosmeticCategory.CAPE;
            case SHIELD -> CosmeticCategory.SHIELD;
            case BACK_WEAPON -> CosmeticCategory.BACK_WEAPON;
        };
    }

    /** A "Hide" or "Show" word beside a section title. */
    private record CategoryButton(Consumer<SkySettings> apply, float x, float y, float w) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + 12; }
    }

    record Entry(Kind kind, String value, String name) {
        boolean gear() { return kind == Kind.SHIELD || kind == Kind.BACK_WEAPON; }
        boolean locked() {
            if (!gear()) return false;
            return CosmeticsLibrary.gear(this).privatePiece() ? !SkyCollection.allowed() : !FounderEffects.allowed();
        }
        boolean colourable() {
            if (gear()) return false;
            if (kind == Kind.HAT) return HatSettings.recolourable(value);
            if (kind == Kind.AURA) return false;
            // A set of a recolourable style takes one colour for its wings, headband and cape.
            return !imageCape() && RECOLOURABLE.contains(value);
        }

        boolean imageCape() { return kind == Kind.BUILTIN_CAPE || kind == Kind.CUSTOM_CAPE; }
        CosmeticCategory category() { return CosmeticsLibrary.category(kind); }
        boolean cape() { return kind == Kind.THEME_CAPE || imageCape(); }
    }

    /** A switch in a tile's popup: its label, and what it reads and writes. */
    private record Prop(String label, BooleanSupplier get, Consumer<Boolean> set) {}

    private record Hit(Entry entry, float x, float y, float w) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + tileH; }
    }

    /** Tile size this frame: it follows the tile width, so previews keep their shape at any row count. */
    private static float tileH = 104, previewH = 84;
    private final List<Hit> hits = new ArrayList<>();
    private final List<CategoryButton> categoryButtons = new ArrayList<>();
    private Entry popup;
    private ColorWheelControl wheel;
    /** Switches of the open popup, as drawn last frame, so presses reach them. */
    private final List<ToggleControl> toggles = new ArrayList<>();
    private final Map<Entry, SkySettings> loadouts = new HashMap<>();
    private GlassControl drag;
    private SliderControl pixelSlider;
    /** Set by {@link #draw} when the pointer is over a tile; the hub shows it in the hint bar. */
    String hoverHint = "";

    /** Status line text, e.g. "Fire wings · Crown · Galaxy cape" or "Nothing worn". */
    static String activeName(SkySettings s) {
        List<String> worn = new ArrayList<>();
        if (s.wingsEnabled && !s.hideWings && (SkyCollection.allowed() || !SkyCollection.privateStyle(s.wingsPattern)) && !CosmeticCatalog.concealedWing(s, s.wingsPattern))
            worn.add(CosmeticStyle.label(CosmeticStyle.of(s.wingsPattern)) + " wings");
        if (s.bandanaEnabled && !s.hideHeadbands && (SkyCollection.allowed() || !SkyCollection.privateStyle(s.bandanaPattern)) && !CosmeticCatalog.concealedSet(s, s.bandanaPattern))
            worn.add(CosmeticStyle.label(CosmeticStyle.of(s.bandanaPattern)) + " headband");
        if (Hats.settings().enabled && !s.hideHats && !CosmeticCatalog.concealedHat(s, Hats.settings().selected))
            worn.add(Hats.name(Hats.settings().selected));
        if (s.auraEnabled && !s.hideAuras) worn.add("Aura");
        if (s.capeEnabled && !s.hideCapes && (SkyCollection.allowed() || !SkyCollection.privateStyle(s.capeTheme)) && !CosmeticCatalog.concealedCape(s)) worn.add((s.capeTheme.isEmpty() ? stripExtension(s.capeName) : capeName(s.capeTheme)) + " cape");
        if (s.shieldEnabled && !s.hideShields) {
            BackGear shield = BackGear.of(s.shieldStyle, CosmeticCategory.SHIELD);
            if (shield.privatePiece() ? SkyCollection.allowed() : FounderEffects.allowed()) worn.add(shield.label);
        }
        if (s.weaponEnabled && !s.hideBackWeapons && SkyCollection.allowed()) worn.add(BackGear.VANILLA_SWORD.label);
        if (NameBadges.worn() != null) worn.add("Badge");
        return worn.isEmpty() ? "Nothing worn" : String.join(" · ", worn);
    }

    private static String capeName(String theme) {
        var look = Portals.capeLook(theme);
        return look != null ? "Portal " + look.label : CosmeticStyle.label(CosmeticStyle.of(theme));
    }

    static List<Entry> entries(SkySettings s) {
        String match = SkyCollection.match(s);
        boolean owner = SkyCollection.allowed();
        var visible = new java.util.ArrayList<Entry>();
        for (Entry e : allEntries()) {
            if (e.category() != null && e.category().hidden(s)) continue;
            if (e.gear() && gear(e).privatePiece() != owner) continue;
            if (SkyCollection.privateStyle(e.value()) ? !owner : concealed(e, s)) continue;
            Family family = family(e);
            // The chosen style takes the base tile's place so a click never moves the popup.
            if (family != null) {
                if (!family.ids.getFirst().equals(e.value())) continue;
                String choice = family.choice(e.kind(), s, match);
                if (!choice.equals(e.value())) {
                    for (Entry member : allEntries()) {
                        if (member.kind() == e.kind() && member.value().equals(choice)) { e = member; break; }
                    }
                }
            }
            if (e.kind() == Kind.SET && e.value().equals(match)) visible.add(0, e);
            else visible.add(e);
        }
        for (var badge : NameBadges.unlocked()) visible.add(new Entry(Kind.BADGE, badge.id(), badge.name()));
        return visible;
    }

    /** Held back by "Enable Imperfection" being off. */
    private static boolean concealed(Entry e, SkySettings s) {
        if (FounderEffects.special(e.value())) return !FounderEffects.allowed();
        return switch (e.kind()) {
            case SET, HEADBAND, THEME_CAPE -> CosmeticCatalog.concealedSet(s, e.value());
            case WINGS -> CosmeticCatalog.concealedWing(s, e.value());
            case HAT -> CosmeticCatalog.concealedHat(s, e.value());
            case BUILTIN_CAPE, CUSTOM_CAPE -> CosmeticCatalog.concealedCapeFile(s, e.value());
            case AURA, SHIELD, BACK_WEAPON, BADGE -> false;
        };
    }

    // Store normal style IDs on every slot. Older loadouts, sync and sky matching
    // continue to resolve the exact artwork and aura they were saved with.
    private record Family(String name, List<String> ids, List<String> labels) {
        String label(String id) { return labels.get(ids.indexOf(id)); }
        String choice(Kind kind, SkySettings s, String match) {
            String slot = switch (kind) {
                case WINGS -> s.wingsEnabled ? s.wingsPattern : "";
                case HEADBAND -> s.bandanaEnabled ? s.bandanaPattern : "";
                case AURA -> s.auraEnabled ? s.collectionAura : "";
                case THEME_CAPE -> s.capeEnabled ? s.capeTheme : "";
                default -> "";
            };
            if (slot != null && ids.contains(slot)) return slot;
            if (kind == Kind.SET) {
                if (s.capeEnabled && ids.contains(s.capeTheme)) return s.capeTheme;
                if (s.wingsEnabled && ids.contains(s.wingsPattern)) return s.wingsPattern;
                if (s.bandanaEnabled && ids.contains(s.bandanaPattern)) return s.bandanaPattern;
            }
            String saved = s.wardrobeStyles.get(ids.getFirst());
            if (saved != null && ids.contains(saved)) return saved;
            return ids.contains(match) ? match : ids.getFirst();
        }
    }

    private static final Family LOGO = new Family("FClient", List.of("FCLIENT", "GALAXY_VEIL"), List.of("Classic", "Galaxy Nova"));
    private static final Family PLAIN = new Family("FClient", List.of("SOLID", "GALAXY_VEIL"), List.of("Classic", "Galaxy Nova"));
    private static final Family PRIVATE_LOGO = new Family("FClient", List.of("FCLIENT", "GALAXY_VEIL", "PYRE", "GLITCH", "PHANTOM", "PIXEL_RUBY", "RED_NOVA"),
            List.of("Classic","Galaxy Nova","Pyre","Glitch","Phantom","Ruby Pixels","Red Nova"));
    private static final Family PRIVATE_PLAIN = new Family("FClient", List.of("SOLID", "GALAXY_VEIL", "PYRE", "GLITCH", "PHANTOM", "PIXEL_RUBY", "RED_NOVA"), PRIVATE_LOGO.labels());
    private static final Family RINGS = new Family("Ringed World", List.of("VERDANT_COURT", "CINDERFALL", "SEAFOAM", "IMPERIAL"),
            List.of("Emerald", "Ember", "Turquoise", "Gold"));
    private static final Family HOLE = new Family("Singularity", List.of("EVENT_HORIZON", "PARALLAX", "RED_SHIFT"),
            List.of("Solar", "Nebula", "Crimson"));
    private static final Family FIRESTORM = new Family("Inferno", List.of("SUNDER", "HELLCROWN"), List.of("Firestorm", "Brimstone"));

    private static Family family(Entry e) {
        return switch (e.value()) {
            case "FCLIENT", "GALAXY_VEIL", "SOLID", "PYRE", "GLITCH", "PHANTOM", "PIXEL_RUBY", "RED_NOVA" -> !CosmeticStyle.exists("GALAXY_VEIL") ? null
                    : e.kind() == Kind.WINGS || e.kind() == Kind.HEADBAND ? (SkyCollection.allowed() ? PRIVATE_PLAIN : PLAIN) : (SkyCollection.allowed() ? PRIVATE_LOGO : LOGO);
            case "VERDANT_COURT", "CINDERFALL", "SEAFOAM", "IMPERIAL" -> RINGS;
            case "EVENT_HORIZON", "PARALLAX", "RED_SHIFT" -> HOLE;
            case "SUNDER", "HELLCROWN" -> FIRESTORM;
            default -> null;
        };
    }

    private static boolean styleMatches(Entry e, String filter) {
        Family family = family(e);
        if (family == null) return false;
        if (family.name.toLowerCase(Locale.ROOT).contains(filter)) return true;
        for (String id : family.ids) {
            if (family.label(id).toLowerCase(Locale.ROOT).contains(filter)
                    || CosmeticStyle.label(CosmeticStyle.of(id)).toLowerCase(Locale.ROOT).contains(filter)
                    || SkyCollection.piece(id) && SkyCollection.hint(id).toLowerCase(Locale.ROOT).contains(filter)) return true;
        }
        return false;
    }

    private static String cloth(Entry e) {
        return e.kind() == Kind.SET && "FCLIENT".equals(e.value()) ? "SOLID" : e.value();
    }

    private CycleControl<String> styles;
    private static final ColorWheelControl SIZE_SAMPLE = new ColorWheelControl(() -> 0xFFFFFF, c -> {});


    private void selectStyle(String id) {
        Family family = family(popup);
        if (family == null || !family.ids.contains(id) || SkyCollection.privateStyle(id) && !SkyCollection.allowed()) return;
        SkySettings s = FellesVisualsClient.settings();
        Kind kind = popup.kind();
        Entry next = allEntries().stream().filter(e -> e.kind() == kind && e.value().equals(id)).findFirst().orElseThrow();
        // Choosing a cape while wearing the complete outfit switches its matching cloth too.
        Entry oldSet = new Entry(Kind.SET, popup.value(), popup.name());
        boolean matching = kind == Kind.THEME_CAPE && worn(oldSet, s);
        s.wardrobeStyles.put(family.ids.getFirst(), id);
        if (family == LOGO || family == PLAIN || family == PRIVATE_LOGO || family == PRIVATE_PLAIN) {
            s.wardrobeStyles.put("SOLID", id.equals("FCLIENT") ? "SOLID" : id);
            s.wardrobeStyles.put("FCLIENT", id.equals("SOLID") ? "FCLIENT" : id);
        }
        if (matching) {
            if (!s.hideWings) s.selectCosmeticStyle(CosmeticCategory.WINGS, id.equals("FCLIENT") ? "SOLID" : id);
            if (!s.hideHeadbands) s.selectCosmeticStyle(CosmeticCategory.HEADBAND, id.equals("FCLIENT") ? "SOLID" : id);
            if (!s.hideAuras && SkyCollection.piece(id)) s.collectionAura = id;
        }
        wear(next, s);
        popup = next;
        wheel = next.colourable() ? new ColorWheelControl(colour(next, s), setColour(next, s)) : null;
        toggles.clear();
        FellesVisualsClient.saveSettings();
    }
    private static List<Entry> cachedEntries;
    private static long cachedEntriesAt;

    /** Every tile. Building the list reads the capes and hats folders, so it is kept for a second, not a frame. */
    private static List<Entry> allEntries() {
        long now = System.nanoTime();
        if (cachedEntries == null || now - cachedEntriesAt > 1_000_000_000L) {
            cachedEntries = List.copyOf(listEntries());
            cachedEntriesAt = now;
        }
        return cachedEntries;
    }

    private static List<Entry> listEntries() {
        List<Entry> out = new ArrayList<>();
        String founder = FounderEffects.FOUNDER, prism = FounderEffects.PRISM;
        out.add(new Entry(Kind.SET, founder, "Founder • Crown of Tides"));
        out.add(new Entry(Kind.HEADBAND, founder, "Founder’s Bandana"));
        out.add(new Entry(Kind.WINGS, founder, "Founder’s Wings"));
        out.add(new Entry(Kind.AURA, founder, "Founder’s Aura"));
        out.add(new Entry(Kind.WINGS, prism, "Prism • Animated Wings"));
        out.add(new Entry(Kind.AURA, prism, "Prism • Eclipse Aura"));
        // A set is one look across wings, headband and cape.
        if (CosmeticStyle.exists("GALAXY_VEIL")) out.add(new Entry(Kind.SET, "FCLIENT", "FClient"));
        for (CosmeticStyle style : CosmeticStyle.values())
            if (style != CosmeticStyle.SOLID && CosmeticCatalog.selectableHeadband(style.name()) && CosmeticCatalog.selectableWing(style.name()))
                out.add(new Entry(Kind.SET, style.name(), CosmeticStyle.label(style)));
        for (CosmeticStyle style : CosmeticStyle.values()) if (CosmeticCatalog.selectableWing(style.name())) out.add(new Entry(Kind.WINGS, style.name(), CosmeticStyle.label(style)));
        for (BackGear gear : BackGear.values())
            out.add(new Entry(gear.slot == CosmeticCategory.SHIELD ? Kind.SHIELD : Kind.BACK_WEAPON, gear.name(), gear.label));
        for (CosmeticStyle style : CosmeticStyle.values()) if (CosmeticCatalog.selectableHeadband(style.name())) out.add(new Entry(Kind.HEADBAND, style.name(), CosmeticStyle.label(style)));
        for (String hat : Hats.all()) out.add(new Entry(Kind.HAT, hat, Hats.name(hat)));
        for (CosmeticStyle style : CosmeticStyle.values()) if (style.celestial())
            out.add(new Entry(Kind.AURA, style.name(), SkyCollection.auraName(style)));
        for (AuraRenderer.Look look : AuraRenderer.LOOKS) out.add(new Entry(Kind.AURA, look.name(), look.name()));
        // The FClient cape leads the shader capes.
        out.add(new Entry(Kind.THEME_CAPE, CosmeticStyle.FCLIENT.name(), CosmeticStyle.label(CosmeticStyle.FCLIENT)));
        for (CosmeticStyle style : CosmeticStyle.values())
            if (style.hasThemedCape() && style != CosmeticStyle.FCLIENT) out.add(new Entry(Kind.THEME_CAPE, style.name(), CosmeticStyle.label(style)));
        for (PortalSettings.Look look : PortalSettings.Look.values()) if (!CosmeticCatalog.retiredCapeTheme(Portals.CAPE_PREFIX + look.name()))
            out.add(new Entry(Kind.THEME_CAPE, Portals.CAPE_PREFIX + look.name(), "Portal " + look.label));
        for (String file : CapeManager.includedNames()) out.add(new Entry(Kind.BUILTIN_CAPE, file, stripExtension(file)));
        for (String file : CapeManager.available()) if (!CapeManager.isIncluded(file)) out.add(new Entry(Kind.CUSTOM_CAPE, file, stripExtension(file)));
        return out;
    }

    private static String stripExtension(String file) { return file.replaceFirst("\\.[A-Za-z]+$", ""); }

    private static String header(Kind kind) {
        return switch (kind) {
            case SET -> "SETS";
            case WINGS -> "WINGS";
            case HEADBAND -> "HEADBAND";
            case HAT -> "HATS";
            case AURA -> "AURA";
            case THEME_CAPE, BUILTIN_CAPE -> "CAPES";
            case CUSTOM_CAPE -> "YOUR CAPES";
            case SHIELD -> "BACK SHIELDS";
            case BACK_WEAPON -> "BACK WEAPONS";
            case BADGE -> "UNLOCKED BADGES";
        };
    }

    private static boolean worn(Entry e, SkySettings s) {
        if (SkyCollection.piece(e.value()) && e.kind() == Kind.AURA) return s.auraEnabled && e.value().equals(s.collectionAura);
        if (FounderEffects.special(e.value())) {
            boolean wings = s.wingsEnabled && e.value().equals(s.wingsPattern);
            boolean band = s.bandanaEnabled && e.value().equals(s.bandanaPattern);
            boolean aura = s.auraEnabled && e.value().equals(s.collectionAura);
            return switch (e.kind()) {
                case SET -> wings && band && aura;
                case WINGS -> wings;
                case HEADBAND -> band;
                case AURA -> aura;
                default -> false;
            };
        }
        return switch (e.kind()) {
            case SET -> (!SkyCollection.piece(e.value()) || s.hideAuras || s.auraEnabled && e.value().equals(s.collectionAura))
                    && (s.hideWings || s.wingsEnabled && cloth(e).equals(s.wingsPattern))
                    && (s.hideHeadbands || s.bandanaEnabled && cloth(e).equals(s.bandanaPattern))
                    && (s.hideCapes || s.capeEnabled && (CosmeticCatalog.setCapeFile(e.value()) != null
                        ? s.capeTheme.isEmpty() && CosmeticCatalog.setCapeFile(e.value()).equals(s.capeName)
                        : e.value().equals(s.capeTheme)))
                    && !(s.hideWings && s.hideHeadbands && s.hideCapes);
            case WINGS -> s.wingsEnabled && e.value().equals(s.wingsPattern);
            case HEADBAND -> s.bandanaEnabled && e.value().equals(s.bandanaPattern);
            case HAT -> Hats.settings().enabled && e.value().equals(Hats.settings().selected);
            case AURA -> s.auraEnabled && !SkyCollection.piece(s.collectionAura) && !FounderEffects.special(s.collectionAura) && look(e).color() == s.auraColor && look(e).color2() == s.auraColor2;
            case THEME_CAPE -> s.capeEnabled && e.value().equals(s.capeTheme);
            case BUILTIN_CAPE, CUSTOM_CAPE -> s.capeEnabled && s.capeTheme.isEmpty() && e.value().equals(s.capeName);
            case SHIELD -> !e.locked() && s.shieldEnabled && e.value().equals(s.shieldStyle);
            case BACK_WEAPON -> !e.locked() && s.weaponEnabled && e.value().equals(s.weaponStyle);
            case BADGE -> NameBadges.worn() != null && NameBadges.worn().id().equals(e.value());
        };
    }

    private static AuraRenderer.Look look(Entry e) {
        return AuraRenderer.LOOKS.stream().filter(l -> l.name().equals(e.value())).findFirst().orElse(AuraRenderer.LOOKS.getFirst());
    }

    /** Wears this entry in its slot (wings, headband, hat or cape); what is worn in the other slots stays on. */
    private static void wear(Entry e, SkySettings s) {
        if (SkyCollection.privateStyle(e.value()) && !SkyCollection.allowed()) return;
        if (SkyCollection.piece(e.value()) && e.kind() == Kind.AURA) {
            s.auraEnabled = true; s.collectionAura = e.value(); return;
        }
        if (FounderEffects.special(e.value())) {
            if (!FounderEffects.allowed()) return;
            boolean set = e.kind() == Kind.SET;
            if (set || e.kind() == Kind.WINGS) { s.wingsEnabled = true; s.wingsPattern = e.value(); }
            if (set || e.kind() == Kind.HEADBAND) { s.bandanaEnabled = true; s.bandanaPattern = e.value(); }
            if (set || e.kind() == Kind.AURA) { s.auraEnabled = true; s.collectionAura = e.value(); }
            return;
        }
        switch (e.kind()) {
            case SET -> {
                // Everything else comes off; the set's wings, headband and cape go on in the slots that are shown.
                s.wingsEnabled = s.bandanaEnabled = s.capeEnabled = s.auraEnabled = false;
                if (SkyCollection.piece(e.value()) && !s.hideAuras) { s.auraEnabled = true; s.collectionAura = e.value(); }
                s.shieldEnabled = s.weaponEnabled = false;
                if (Hats.settings().enabled) { Hats.settings().enabled = false; Hats.save(); }
                if (!s.hideWings) { s.wingsEnabled = true; s.selectCosmeticStyle(CosmeticCategory.WINGS, cloth(e)); }
                if (!s.hideHeadbands) { s.bandanaEnabled = true; s.selectCosmeticStyle(CosmeticCategory.HEADBAND, cloth(e)); }
                if (!s.hideCapes) {
                    s.wearOnBack(CosmeticCategory.CAPE);
                    String image = CosmeticCatalog.setCapeFile(e.value());
                    if (image != null) { s.capeTheme = ""; s.capeName = image; }
                    else s.selectCosmeticStyle(CosmeticCategory.CAPE, e.value());
                }
            }
            case WINGS -> { s.wingsEnabled = true; s.selectCosmeticStyle(CosmeticCategory.WINGS, cloth(e)); }
            case HEADBAND -> { s.bandanaEnabled = true; s.selectCosmeticStyle(CosmeticCategory.HEADBAND, cloth(e)); }
            case HAT -> {
                Hats.settings().enabled = true;
                Hats.settings().selected = e.value();
                Hats.save();
            }
            case AURA -> { s.collectionAura = ""; s.auraEnabled = true; s.auraColor = look(e).color(); s.auraColor2 = look(e).color2(); }
            case THEME_CAPE -> { s.wearOnBack(CosmeticCategory.CAPE); s.selectCosmeticStyle(CosmeticCategory.CAPE, e.value()); }
            case BUILTIN_CAPE, CUSTOM_CAPE -> { s.wearOnBack(CosmeticCategory.CAPE); s.capeTheme = ""; s.capeName = e.value(); }
            case SHIELD -> { if (!e.locked()) { s.wearOnBack(CosmeticCategory.SHIELD); s.shieldStyle = e.value(); } }
            case BACK_WEAPON -> { if (!e.locked()) { s.wearOnBack(CosmeticCategory.BACK_WEAPON); s.weaponStyle = e.value(); } }
            case BADGE -> NameBadges.wear(e.value());
        }
    }

    /** Takes off whatever is worn in this entry's slot. */
    private static void takeOff(Entry e, SkySettings s) {
        switch (e.kind()) {
            case SET -> {
                s.wingsEnabled = s.bandanaEnabled = false;
                if (SkyCollection.piece(e.value()) && e.value().equals(s.collectionAura)) s.auraEnabled = false;
                if (FounderEffects.special(e.value())) s.auraEnabled = false;
                else s.capeEnabled = false;
            }
            case WINGS -> s.wingsEnabled = false;
            case HEADBAND -> s.bandanaEnabled = false;
            case HAT -> {
                Hats.settings().enabled = false;
                Hats.save();
            }
            case AURA -> s.auraEnabled = false;
            case THEME_CAPE, BUILTIN_CAPE, CUSTOM_CAPE -> s.capeEnabled = false;
            case SHIELD -> s.shieldEnabled = false;
            case BACK_WEAPON -> s.weaponEnabled = false;
            case BADGE -> NameBadges.wear(null);
        }
    }

    /**
     * What a tile's preview player wears: only this tile's cosmetic, with the player's colours, auras and cloth,
     * and a slight breeze so a cape flows without flapping. Each tile keeps one object, so its cloth stays its own.
     */
    private SkySettings loadoutFor(Entry e, SkySettings s) {
        SkySettings loadout = loadouts.computeIfAbsent(e, key -> new SkySettings());
        // Only listed entries get a preview, so a tile never conceals its own cosmetic.
        loadout.enableImperfection = true;
        if (FounderEffects.special(e.value())) {
            wear(e, loadout);
            return loadout;
        }
        loadout.wingsColor = s.cosmeticColor(CosmeticCategory.WINGS, cloth(e));
        loadout.bandanaColor = s.cosmeticColor(CosmeticCategory.HEADBAND, cloth(e));
        loadout.capeColor = s.cosmeticColor(CosmeticCategory.CAPE, e.value());
        loadout.wingsAura = s.wingsAura;
        loadout.bandanaAura = s.bandanaAura;
        boolean set = e.kind() == Kind.SET;
        loadout.shieldEnabled = e.kind() == Kind.SHIELD;
        loadout.weaponEnabled = e.kind() == Kind.BACK_WEAPON;
        if (e.gear()) {
            if (loadout.shieldEnabled) loadout.shieldStyle = e.value();
            else loadout.weaponStyle = e.value();
        }
        loadout.wingsEnabled = e.kind() == Kind.WINGS || set && !s.hideWings;
        if (e.kind() == Kind.WINGS || set) loadout.wingsPattern = cloth(e);
        loadout.bandanaEnabled = e.kind() == Kind.HEADBAND || set && !s.hideHeadbands;
        if (e.kind() == Kind.HEADBAND || set) loadout.bandanaPattern = cloth(e);
        loadout.hatPreview = e.kind() == Kind.HAT ? e.value() : "";
        boolean celestial = SkyCollection.piece(e.value());
        loadout.auraEnabled = e.kind() == Kind.AURA || celestial && set && !s.hideAuras;
        if (celestial) {
            loadout.collectionAura = e.value();
            loadout.auraSize = s.auraSize; loadout.auraIntensity = s.auraIntensity;
        } else if (e.kind() == Kind.AURA) {
            loadout.auraColor = look(e).color(); loadout.auraColor2 = look(e).color2();
            loadout.auraFlames = s.auraFlames; loadout.auraLightning = s.auraLightning; loadout.auraPulse = s.auraPulse;
            loadout.auraEmbers = s.auraEmbers; loadout.auraOrbit = s.auraOrbit; loadout.auraGround = s.auraGround;
            loadout.auraSize = s.auraSize; loadout.auraIntensity = s.auraIntensity;
        }
        loadout.capeEnabled = e.cape() || set && !s.hideCapes;
        String setImage = set ? CosmeticCatalog.setCapeFile(e.value()) : null;
        loadout.capeTheme = e.kind() == Kind.THEME_CAPE || set && setImage == null ? e.value() : "";
        loadout.capeName = e.imageCape() ? e.value() : setImage != null ? setImage : "";
        loadout.capeElytra = false;
        loadout.clothCape = true;
        loadout.clothSway = s.clothSway;
        loadout.clothWeight = s.clothWeight;
        loadout.clothStiffness = s.clothStiffness;
        loadout.clothDamping = s.clothDamping;
        loadout.clothTurnResponse = s.clothTurnResponse;
        loadout.clothMovementResponse = s.clothMovementResponse;
        loadout.clothWindResponse = 0.3f;
        return loadout;
    }


    private static BackGear gear(Entry e) {
        return BackGear.of(e.value(), e.category());
    }

    private static IntSupplier colour(Entry e, SkySettings s) {
        return switch (e.kind()) {
            case HAT -> () -> Hats.settings().color(e.value());
            case SET -> () -> "FCLIENT".equals(e.value()) ? s.cosmeticColor(CosmeticCategory.CAPE, e.value()) : s.cosmeticColor(CosmeticCategory.WINGS, cloth(e));
            default -> () -> s.cosmeticColor(e.category(), e.value());
        };
    }

    private static IntConsumer setColour(Entry e, SkySettings s) {
        return switch (e.kind()) {
            case HAT -> c -> { Hats.settings().setColor(e.value(), c); Hats.save(); };
            case SET -> c -> {
                if ("FCLIENT".equals(e.value())) {
                    s.setCosmeticColor(CosmeticCategory.WINGS, "SOLID", c);
                    s.setCosmeticColor(CosmeticCategory.HEADBAND, "SOLID", c);
                    s.setCosmeticColor(CosmeticCategory.CAPE, "FCLIENT", c);
                } else s.setSetColor(e.value(), c);
                FellesVisualsClient.saveSettings();
            };
            default -> c -> { s.setCosmeticColor(e.category(), e.value(), c); FellesVisualsClient.saveSettings(); };
        };
    }

    /** Draws the tiles from {@code y} and returns the y below them; tiles outside [top, bottom] skip their preview. */
    float draw(UiContext ui, float x, float y, float w, int mouseX, int mouseY, boolean inView, float top, float bottom,
               String query, Filter category, CapeSource capeSource) {
        SkySettings s = FellesVisualsClient.settings();
        hits.clear();
        categoryButtons.clear();
        hoverHint = "";
        TilePreviews.beginFrame();
        if (!category.catalog()) {
            popup = null;
            return y;
        }
        matchedSet = SkyCollection.match(s);
        String filter = query.strip().toLowerCase(Locale.ROOT);
        List<Entry> entries = entries(s).stream().filter(category::matches)
                .filter(e -> category != Filter.CAPES || capeSource.kind == null || e.kind() == capeSource.kind)
                .filter(e -> filter.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(filter)
                || SkyCollection.piece(e.value()) && SkyCollection.hint(e.value()).toLowerCase(Locale.ROOT).contains(filter)
                || styleMatches(e, filter) || header(e.kind()).toLowerCase(Locale.ROOT).contains(filter)).toList();
        // The chosen row count, but never tiles too narrow to show a player.
        int cols = Math.max(1, Math.min(HubLook.get().cosmeticsPerRow, (int) ((w + GAP) / (62 + GAP))));
        float tw = (w - GAP * (cols - 1)) / cols;
        tileH = Math.clamp(tw * 0.81f, 60, 170);
        previewH = tileH - 15;
        Kind shown = null;
        int index = 0;
        for (Entry e : entries) {
            if (shown == null || !header(e.kind()).equals(header(shown))) {
                if (shown != null) y += (index + cols - 1) / cols * (tileH + GAP) + 4;
                boolean newCategory = shown == null || category(shown) != e.category();
                shown = e.kind();
                index = 0;
                ui.text(header(shown), x + 4, y + 3, UiContext.TEXT_FAINT);
                if (newCategory && e.category() != null) categoryButton(ui, e.category(), true, x + w - HIDE_WIDTH, y, mouseX, mouseY, inView);
                y += HEADER;
            }
            float tx = x + (index % cols) * (tw + GAP), ty = y + (index / cols) * (tileH + GAP);
            boolean over = inView && mouseX >= tx && mouseX < tx + tw && mouseY >= ty && mouseY < ty + tileH;
            drawTile(ui, e, s, tx, ty, tw, over, top, bottom);
            if (over && e.locked()) hoverHint = "The Vanguard Shield requires Founder rank.";
            else if (over && e.kind() == Kind.BADGE) hoverHint = worn(e, s) ? "Worn beside your name. Click to take it off."
                    : NameBadges.of(e.value()).hint() + " Click to wear it beside your name.";
            else if (over && e.kind() == Kind.SET) hoverHint = worn(e, s) ? "Click to take the set off."
                    : SkyCollection.piece(e.value()) ? SkyCollection.hint(e.value())
                    : FounderEffects.special(e.value()) ? "Wear the Founder bandana, wings and aura together."
                    : "Click to take everything off and wear this set: wings, headband and cape.";
            else if (over) hoverHint = worn(e, s) ? "Click to take it off."
                    : e.colourable() ? "Click to wear it · right-click to change its color." : "Click to wear it in place of what is worn in its slot.";
            if (over && family(e) != null) {
                Family family = family(e);
                hoverHint = family.name + " · " + family.label(e.value()) + " · Right-click for styles";
            }
            hits.add(new Hit(e, tx, ty, tw));
            index++;
        }
        if (shown != null) y += (index + cols - 1) / cols * (tileH + GAP) + 4;
        boolean promptImport = filter.isEmpty() && !s.hideCapes && (category == Filter.ALL
                || category == Filter.CAPES && capeSource == CapeSource.CUSTOM)
                && entries.stream().noneMatch(e -> e.kind() == Kind.CUSTOM_CAPE);
        String notice = category == Filter.BADGES && filter.isEmpty() ? NameBadges.notice() : "";
        if (!notice.isEmpty()) {
            for (String line : TextLines.of(ui.font(), notice, w - 8, 4)) { ui.text(line, x + 4, y + 4, UiContext.TEXT_DIM); y += 10; }
            y += 10;
        } else if (promptImport) {
            ui.text(header(Kind.CUSTOM_CAPE), x + 4, y + 3, UiContext.TEXT_FAINT);
            float ly = y + HEADER + 3;
            for (String line : TextLines.of(ui.font(), "Drop an image on this window to add your own cape.", w - 8, 3)) { ui.text(line, x + 4, ly, UiContext.TEXT_DIM); ly += 10; }
            y = ly + 7;
        } else if (entries.isEmpty()) {
            ui.text("No cosmetics match", x + 4, y + 6, UiContext.TEXT);
            ui.text(filter.isEmpty() ? "Nothing in this group yet." : "Try a shorter word.", x + 4, y + 18, UiContext.TEXT_DIM);
            y += HEADER + 18;
        }
        return filter.isEmpty() ? drawHidden(ui, s, category, x, y, w, mouseX, mouseY, inView) : y;
    }

    /** The slots taken out of the tab, each with the way back. */
    private float drawHidden(UiContext ui, SkySettings s, Filter filter, float x, float y, float w, int mouseX, int mouseY, boolean inView) {
        List<CosmeticCategory> hidden = java.util.Arrays.stream(CosmeticCategory.values())
                .filter(filter::includesSlot).filter(c -> c.hidden(s)).toList();
        if (hidden.isEmpty()) return y;
        ui.text("HIDDEN", x + 4, y + 3, UiContext.TEXT_FAINT);
        y += HEADER;
        for (CosmeticCategory category : hidden) {
            ui.text(category.label, x + 4, y + 2, UiContext.TEXT_DIM);
            categoryButton(ui, category, false, x + 4 + ui.font().width(category.label) + 10, y, mouseX, mouseY, inView);
            y += 14;
        }
        return y + 4;
    }

    private void categoryButton(UiContext ui, CosmeticCategory category, boolean hide, float x, float y, int mouseX, int mouseY, boolean inView) {
        if (category == null) return;
        hideButton(ui, category.label.toLowerCase(Locale.ROOT), s -> category.setHidden(s, hide), hide, x, y, mouseX, mouseY, inView);
    }

    private void hideButton(UiContext ui, String what, Consumer<SkySettings> apply, boolean hide, float x, float y, int mouseX, int mouseY, boolean inView) {
        CategoryButton button = new CategoryButton(apply, x, y, HIDE_WIDTH);
        boolean over = inView && button.contains(mouseX, mouseY);
        ui.text(hide ? "Hide" : "Show", x, y + (hide ? 3 : 2), over ? UiContext.TEXT : UiContext.TEXT_FAINT);
        if (over) hoverHint = hide ? "Hide " + what + ": gone from this tab and not worn. Bring them back below or in Settings."
            : "Bring " + what + " back.";
        categoryButtons.add(button);
    }

    private String matchedSet = "";

    private void drawTile(UiContext ui, Entry e, SkySettings s, float tx, float ty, float tw, boolean over, float top, float bottom) {
        boolean isWorn = worn(e, s);
        int accent = ui.accent();
        if (ty + tileH < top || ty > bottom) {
            // Up to most of a view above and below is drawn ahead, so scrolling never shows unfinished tiles.
            float ahead = Math.max(2 * tileH, (bottom - top) * 0.75f);
            if (e.kind() != Kind.BADGE && ty + tileH >= top - ahead && ty <= bottom + ahead) drawPreviewAhead(e, s, tx + 2, ty + 2, tw - 4, previewH - 4, ui);
            return;
        }
        Glass.gradient(ui.g(), tx, ty, tw, tileH, UiContext.CARD_RADIUS, ui.c(isWorn ? 0x3958CAD9 : 0x25FFFFFF), ui.c(isWorn ? 0x28439AAF : 0x14FFFFFF));
        Glass.outline(ui.g(), tx, ty, tw, tileH, UiContext.CARD_RADIUS,
                ui.c(isWorn ? Glass.withAlpha(accent, 0xA0) : over ? 0x40FFFFFF : 0x20FFFFFF), ui.c(0x0AFFFFFF));
        // The tile under the pointer and the one being recoloured stay live; the others take turns (TilePreviews).
        if (e.kind() == Kind.BADGE) {
            float size = Math.min(48, Math.min(tw, previewH) * 0.62f);
            Glass.image(ui.g(), NameBadges.of(e.value()).image(), tx + (tw - size) / 2, ty + 3 + (previewH - size) / 2, size, size, ui.c(0xFFFFFFFF));
        } else drawPreview(ui, e, s, tx + 2, ty + 2, tw - 4, previewH - 4, over || e.equals(popup));
        if (isWorn) {
            Glass.circle(ui.g(), tx + 9, ty + 9, 5, ui.c(0xFF69DCEB));
            ui.centered("✓", tx + 9, ty + 5, UiContext.INK);
        }
        if (e.kind() == Kind.SET && !matchedSet.isEmpty() && e.value().equals(matchedSet)) {
            float chip = ui.font().width("Sky") + 9;
            Glass.rect(ui.g(), tx + tw - chip - 4, ty + 4, chip, 12, 4, ui.c(0xDD12202A));
            ui.centered("Sky", tx + tw - chip / 2 - 4, ty + 6, 0xFFA8FCE2);
        }
        if (e.colourable()) {
            Glass.circle(ui.g(), tx + tw - 10, ty + 10, 5f, ui.c(0x80FFFFFF));
            int dot = colour(e, s).getAsInt();
            Glass.circle(ui.g(), tx + tw - 10, ty + 10, 3.8f, ui.c(0xFF000000 | dot));
        }
        if (e.locked()) {
            // Dimmed, with the rank it takes written across the preview.
            Glass.gradient(ui.g(), tx + 2, ty + 2, tw - 4, previewH - 4, 8, ui.c(0x8C05070C), ui.c(0xA605070C));
            float chip = ui.font().width("Founder only") + 12;
            Glass.rect(ui.g(), tx + (tw - chip) / 2, ty + previewH - 20, chip, 14, 5, ui.c(0xE6101420));
            ui.centered("Founder only", tx + tw / 2, ty + previewH - 17, 0xFF55FFFF);
        }
        Family family = family(e);
        if (family != null) {
            float chip = ui.font().width("Styles") + 9;
            Glass.rect(ui.g(), tx + 5, ty + previewH - 16, chip, 12, 4, ui.c(0xDB0C1420));
            ui.centered("Styles", tx + 5 + chip / 2, ty + previewH - 14, 0xFFE1EFFC);
        }
        String[] name = TextLines.of(ui.font(), family != null ? family.name : e.name(), tw - 6, 2);
        float line = ty + previewH + 2;
        if (name.length > 1) {
            // A long name takes a second line over the foot of the picture.
            line -= 9;
            Glass.rect(ui.g(), tx + 1, line - 2, tw - 2, 21, 4, ui.c(0xC810151E));
        }
        for (String part : name) { ui.centered(part, tx + tw / 2, line, isWorn || over ? UiContext.TEXT : UiContext.TEXT_DIM); line += 9; }
        if (e.equals(focus)) Glass.outline(ui.g(), tx, ty, tw, tileH, UiContext.CARD_RADIUS, ui.c(accent | 0xFF000000), ui.c(accent | 0xFF000000));
    }

    /** The player turning on the background beside the window, wearing whatever is worn. */
    void drawWornPreview(UiContext ui, float x0, float y0, float x1, float y1) {
        var player = Minecraft.getInstance().player;
        float yaw = previewYaw();
        float pitch = HubLook.get().previewPitch;
        float padding = Math.min(26, (y1 - y0) * 0.08f);
        float scale = Math.max(1, Math.min((y1 - y0 - 2 * padding) / 2.3f, (x1 - x0) / 2.5f));
        drawNameTag(ui, (x0 + x1) / 2, Math.max(y0, (y0 + y1) / 2 - scale - 13), x1 - x0 - 8);
        if (player == null) {
            EntityPreview.drawOffline(ui.g(), Math.round(x0), Math.round(y0 + padding), Math.round(x1), Math.round(y1 - padding), scale, yaw, null);
            return;
        }
        EntityPreview.draw(ui.g(), player, Math.round(x0), Math.round(y0 + padding), Math.round(x1), Math.round(y1 - padding),
                scale, yaw, pitch, 0f, DeathMotion.VANILLA, null);
    }

    /** The name over the preview's head with the worn badge, as other players see it. */
    private static void drawNameTag(UiContext ui, float cx, float y, float room) {
        NameBadges.Badge badge = NameBadges.worn();
        if (badge == null) return;
        String name = ui.fit(NameBadges.playerName(), room - 18);
        float w = ui.font().width(name) + 18, x = Math.round(cx - w / 2);
        Glass.rect(ui.g(), x, y, w, 12, 2, ui.c(0x70000000));
        Glass.image(ui.g(), badge.image(), x + 3, y + 1.5f, 9, 9, ui.c(0xFFFFFFFF));
        ui.text(name, x + 15, y + 2, UiContext.TEXT);
    }

    /** Turning by itself, or held where the player last dragged it. */
    private static float previewYaw() {
        return HubLook.get().previewYaw();
    }

    /** Library tiles are independent of the large equipped-player preview's freeze and drag controls. */
    private void drawPreview(UiContext ui, Entry e, SkySettings s, float x, float y, float w, float h, boolean live) {
        var player = Minecraft.getInstance().player;
        float yaw = HubLook.get().tilePreviewYaw(e.cape() || e.gear());
        // The wide wings (feathered, dragon, petal and blade) are shown a little smaller so their tips stay in the tile.
        float scale = h / (e.kind() == Kind.WINGS && WIDE_WINGS.contains(e.value()) ? 2.75f : 2.2f);
        SkySettings loadout = loadoutFor(e, s);
        TilePreviews.draw(ui.g(), e, live, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h), scale,
                () -> player == null ? EntityPreview.offlineState(yaw, loadout)
                        : EntityPreview.state(player, yaw, 0f, DeathMotion.VANILLA, loadout));
    }

    /** The picture of a tile just outside the view, drawn ahead of time and not shown. */
    private void drawPreviewAhead(Entry e, SkySettings s, float x, float y, float w, float h, UiContext ui) {
        var player = Minecraft.getInstance().player;
        float yaw = HubLook.get().tilePreviewYaw(e.cape() || e.gear());
        float scale = h / (e.kind() == Kind.WINGS && WIDE_WINGS.contains(e.value()) ? 2.75f : 2.2f);
        SkySettings loadout = loadoutFor(e, s);
        TilePreviews.drawAhead(ui.g(), e, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h), scale,
                () -> player == null ? EntityPreview.offlineState(yaw, loadout)
                        : EntityPreview.state(player, yaw, 0f, DeathMotion.VANILLA, loadout));
    }

    /** Returns every tile's picture; called when the hub closes. */
    static void release() { TilePreviews.release(); }


    /** The switches a tile's popup offers beyond its colour, each reading and writing one setting. */
    private static List<Prop> props(Entry e, SkySettings s) {
        if (e.kind() == Kind.AURA && SkyCollection.piece(e.value())) return List.of();
        if (FounderEffects.special(e.value())) return List.of();
        List<Prop> out = new ArrayList<>();
        if (e.kind() == Kind.WINGS || e.kind() == Kind.HEADBAND) {
            boolean wings = e.kind() == Kind.WINGS;
            if (!"SOLID".equals(e.value()) && !"MIST".equals(e.value()) && !(SkyCollection.privateStyle(e.value()) && !SkyCollection.piece(e.value()))) {
                out.add(new Prop("Aura", () -> wings ? s.wingsAura : s.bandanaAura, v -> { if (wings) s.wingsAura = v; else s.bandanaAura = v; }));
            }
        }
        if (e.kind() == Kind.AURA) {
            out.add(new Prop("Flames", () -> s.auraFlames, v -> s.auraFlames = v));
            out.add(new Prop("Lightning", () -> s.auraLightning, v -> s.auraLightning = v));
            out.add(new Prop("Pulse waves", () -> s.auraPulse, v -> s.auraPulse = v));
            out.add(new Prop("Embers", () -> s.auraEmbers, v -> s.auraEmbers = v));
            out.add(new Prop("Orbiting light", () -> s.auraOrbit, v -> s.auraOrbit = v));
            out.add(new Prop("Ground circle", () -> s.auraGround, v -> s.auraGround = v));
        }
        if (e.locked()) return List.of();
        if (e.kind() == Kind.SHIELD) out.add(new Prop("Stow for real shield", () -> s.shieldHideWhenHeld, v -> s.shieldHideWhenHeld = v));
        if (e.imageCape()) {
            if (dev.felle.visuals.cosmetics.CapeImages.animated(e.value())) out.add(new Prop(dev.felle.visuals.cosmetics.CapeImages.video(e.value()) ? "Play video" : "Animate GIF", () -> s.capeAnimate, v -> s.capeAnimate = v));
            out.add(new Prop("Also on elytra", () -> s.capeElytra, v -> s.capeElytra = v));
        }
        return out;
    }

    /** The popup of the tile that was right-clicked: its colour wheel and switches, above everything else in the view. */
    void drawPopup(UiContext ui, float viewTop, float viewBottom) {
        if (popup == null) return;
        Hit anchor = hitFor(popup);
        if (anchor == null || anchor.y() < viewTop || anchor.y() + tileH > viewBottom) {
            popup = null;
            return;
        }
        List<Prop> rows = new ArrayList<>(props(popup, FellesVisualsClient.settings()));
        boolean hasWheel = wheel != null;
        float wheelH = hasWheel ? wheel.preferredHeight() : 0;
        Family group = family(popup);
        boolean logo = group == PRIVATE_LOGO || group == PRIVATE_PLAIN || group == LOGO || group == PLAIN;
        float pw = hasWheel || logo ? SIZE_SAMPLE.preferredWidth(ui.font()) + 2 * POPUP_PAD : 170;
        float ph = 2 * POPUP_PAD + (styles != null ? PROP_H : 0) + (hasWheel ? wheelH + 6 : 0) + rows.size() * PROP_H + (pixelSlider != null ? 38 : 0);
        float px = Math.max(4, anchor.x() + anchor.w() - pw), py = anchor.y() + tileH + 4;
        float reserved = ph;
        if (logo) {
            // Reserve enough room for Nova's colour picker and switch even on a fixed-colour style.
            if (!hasWheel) reserved += SIZE_SAMPLE.preferredHeight() + 6;
            if ((popup.kind()==Kind.WINGS || popup.kind()==Kind.HEADBAND) && !popup.value().equals("GALAXY_VEIL"))
                reserved += PROP_H;
        }
        if (py + reserved > viewBottom) py = Math.max(viewTop, anchor.y() - reserved - 4);
        Glass.gradient(ui.g(), px, py, pw, ph, 10, ui.c(0xF01E1F21), ui.c(0xF60E0F10));
        Glass.outline(ui.g(), px, py, pw, ph, 10, ui.c(0x40FFFFFF), ui.c(0x12FFFFFF));
        float ry = py + POPUP_PAD;
        if (styles != null) {
            ui.text("Style", px + POPUP_PAD, ry + 6, UiContext.TEXT);
            styles.at(px + POPUP_PAD + 33, ry + 1, pw - POPUP_PAD * 2 - 33, 18).render(ui);
            ry += PROP_H;
        }
        if (hasWheel) {
            wheel.at(px + POPUP_PAD, ry, pw - 2 * POPUP_PAD, wheelH).render(ui);
            ry += wheelH + 6;
        }
        toggles.clear();
        for (Prop prop : rows) {
            ui.text(prop.label(), px + POPUP_PAD, ry + 6, UiContext.TEXT);
            ToggleControl toggle = new ToggleControl(prop.get(), prop.set());
            toggle.at(px + pw - POPUP_PAD - 26, ry + 4, 26, 14).render(ui);
            toggles.add(toggle);
            ry += PROP_H;
        }
        if (pixelSlider != null) {
            ui.text("Resolution: " + CapeManager.pixelationLabel(popup.value()), px + POPUP_PAD, ry + 2, UiContext.TEXT);
            pixelSlider.at(px + POPUP_PAD, ry + 14, pw - 2 * POPUP_PAD, 20).render(ui);
        }
    }

    /** The tile the keyboard is on. */
    private Entry focus;

    /** Moves the keyboard to a tile beside, above or below; false when there are no tiles. */
    boolean move(int direction, boolean vertical) {
        if (hits.isEmpty()) return false;
        popup = null;
        Hit from = focus == null ? null : hitFor(focus);
        if (from == null) { focus = hits.getFirst().entry(); return true; }
        if (!vertical) {
            focus = hits.get(Math.floorMod(hits.indexOf(from) + direction, hits.size())).entry();
            return true;
        }
        Hit best = null;
        float shortest = Float.MAX_VALUE;
        for (Hit hit : hits) {
            float down = (hit.y() - from.y()) * direction;
            if (down < 1) continue;
            float distance = down * 100 + Math.abs(hit.x() - from.x());
            if (distance < shortest) { shortest = distance; best = hit; }
        }
        if (best != null) focus = best.entry();
        return true;
    }

    /** Top and bottom of the tile the keyboard is on, for scrolling it into view. */
    float[] focused() {
        Hit hit = focus == null ? null : hitFor(focus);
        return hit == null ? new float[] {0, 0} : new float[] {hit.y(), hit.y() + tileH};
    }

    /** Wears or takes off that tile, or opens its options. */
    boolean use(boolean options) {
        Hit hit = focus == null ? null : hitFor(focus);
        return hit != null && press(hit.x() + hit.w() / 2, hit.y() + tileH / 2, options);
    }

    private Hit hitFor(Entry entry) {
        for (Hit hit : hits) if (hit.entry().equals(entry)) return hit;
        return null;
    }

    /**
     * Handles a press on the tiles or on the open colour wheel. Returns whether it was used; a wheel press
     * is then fetched with {@link #takeDrag()} so the hub can forward the drag to it.
     */
    boolean press(double mx, double my, boolean right) {
        drag = null;
        if (popup == null && !right) for (CategoryButton button : categoryButtons) {
            if (!button.contains(mx, my)) continue;
            button.apply().accept(FellesVisualsClient.settings());
            FellesVisualsClient.saveSettings();
            return true;
        }
        if (popup != null) {
            if (styles != null && styles.contains(mx, my)) {
                styles.mouseClicked(mx, my);
                return true;
            }
            if (pixelSlider != null && pixelSlider.contains(mx, my)) {
                if (pixelSlider.mouseClicked(mx, my)) drag = pixelSlider;
                return true;
            }
            if (wheel != null && wheel.contains(mx, my)) {
                if (wheel.mouseClicked(mx, my)) drag = wheel;
                return true;
            }
            for (ToggleControl toggle : toggles) {
                if (toggle.contains(mx, my)) {
                    toggle.mouseClicked(mx, my);
                    return true;
                }
            }
            popup = null;
            pixelSlider = null;
            return true;
        }
        for (Hit hit : hits) {
            if (!hit.contains(mx, my)) continue;
            SkySettings s = FellesVisualsClient.settings();
            Entry e = hit.entry();
            if (right) {
                Family family = family(e);
                if (family != null || e.colourable() || !props(e, s).isEmpty()) {
                    styles = family == null ? null : new CycleControl<>(family.ids, family::label, () -> popup.value(), this::selectStyle);
                    popup = e;
                    wheel = e.colourable() ? new ColorWheelControl(colour(e, s), setColour(e, s)) : null;
                    pixelSlider = e.imageCape() ? new SliderControl(0, 1, 0.01,
                            () -> CapeManager.pixelation(e.value()), v -> CapeManager.setPixelation(e.value(), (float) v),
                            v -> Math.round(v * 100) + "%") : null;
                    toggles.clear();
                }
            } else if (e.locked()) {
                // The hint says what it takes; a locked piece is not put on.
            } else if (worn(e, s)) {
                takeOff(e, s);
            } else {
                wear(e, s);
            }
            return true;
        }
        return false;
    }

    GlassControl takeDrag() {
        GlassControl pending = drag;
        drag = null;
        return pending;
    }
}
