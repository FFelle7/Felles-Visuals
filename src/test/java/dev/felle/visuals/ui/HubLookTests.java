package dev.felle.visuals.ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/** Appearance survives restarts, remains readable, and recovers from old or broken files. */
public final class HubLookTests {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of("build"), "hub-look-");
        Path file = dir.resolve("look.json");
        try {
            HubLook turning = new HubLook();
            assert turning.tilePreviewYaw(false, 1_000_000_000L) == 200f;
            assert turning.tilePreviewYaw(true, 1_000_000_000L) == 158f : "Cape tiles keep their rear view";
            assert turning.previewYaw(1_000_000_000L) == 200f;
            assert turning.previewYaw(3_000_000_000L) == 224f : "Spin advances smoothly at twelve degrees per second";
            turning.setSpinPreviews(false, 3_000_000_000L);
            assert turning.previewYaw(9_000_000_000L) == 224f : "Freeze holds the currently visible angle";
            assert turning.tilePreviewYaw(false, 9_000_000_000L) == 296f : "Freezing the large character does not freeze cosmetic tiles";
            assert turning.tilePreviewYaw(true, 9_000_000_000L) == 158f : "Freezing the large character does not turn cape tiles";
            turning.previewYaw = 350f;
            turning.setSpinPreviews(true, 9_000_000_000L);
            assert turning.previewYaw(10_000_000_000L) == 2f : "Resume starts at the dragged angle and wraps";
            turning.resetPreviewAngle(10_000_000_000L);
            assert turning.previewYaw(10_000_000_000L) == 200f;
            assert turning.tilePreviewYaw(false, 10_000_000_000L) == 308f : "Resetting the large character does not reset cosmetic tiles";
            turning.previewYaw = 10;
            turning.reset();
            assert turning.previewYaw == 200f && turning.spinPreviews : "Reset restores the preview angle too";
            HubLook look = HubLook.load(file);
            assert look.size == HubLook.Size.NORMAL && look.blur && !look.openingFade;
            look.background = 0x163342;
            look.opacity = .55f;
            look.accentMode = HubLook.AccentMode.CUSTOM;
            look.customAccent = 0x23C6AA;
            look.cornerRadius = 5;
            look.outlineStrength = 1.6f;
            look.size = HubLook.Size.LARGE;
            look.openingFade = true;
            look.blur = false;
            look.cosmeticsPerRow = 6;
            look.spinPreviews = false;
            look.previewYaw = 123f;
            look.save(file);
            HubLook copy = HubLook.load(file);
            assert copy.background == look.background && copy.opacity == .55f;
            assert copy.accent(0xFFFFFF) == 0x23C6AA && copy.cornerRadius == 5;
            assert copy.size == HubLook.Size.NORMAL && Math.abs(copy.windowScale - 1.2f) < .001f : "a saved Large window becomes the slider";
            assert copy.openingFade && !copy.blur;
            assert copy.cosmeticsPerRow == 6 && !copy.spinPreviews && copy.previewYaw == 123f;
            copy.cosmeticsPerRow = 12; copy.previewYaw = -30; copy.normalize();
            assert copy.cosmeticsPerRow == 8 && copy.previewYaw == 330f;
            assert Math.abs(copy.outlineStrength - 1.6f) < .001f;
            copy.accentMode = HubLook.AccentMode.MODULE;
            assert copy.accent(0xAABBCC) == 0xAABBCC;
            Files.writeString(file, "{\"background\":16777215,\"opacity\":99,\"cornerRadius\":-8,\"outlineStrength\":99,\"size\":\"RETIRED\",\"accentMode\":null}");
            copy = HubLook.load(file);
            assert (copy.background >> 16 & 255) <= 66 && (copy.background >> 8 & 255) <= 66 && (copy.background & 255) <= 66 : "Keep white text readable";
            assert copy.opacity == 1 && copy.cornerRadius == 0 && copy.outlineStrength == 2;
            assert copy.size == HubLook.Size.NORMAL && copy.accentMode == HubLook.AccentMode.MODULE;
            copy.opacity = Float.NaN;
            copy.cornerRadius = Float.POSITIVE_INFINITY;
            copy.save(file);
            assert HubLook.load(file).opacity == 1 && HubLook.load(file).cornerRadius == new HubLook().cornerRadius : "An unreadable radius returns to this build's own standard";
            Files.writeString(file, "{ broken");
            assert HubLook.load(file).size == HubLook.Size.NORMAL;
            Files.writeString(file, "null");
            assert HubLook.load(file).blur;
            Files.writeString(file, "{\"background\":2764601,\"opacity\":0.61,\"cornerRadius\":4.0,\"outlineStrength\":1.0,\"blur\":false}");
            copy = HubLook.load(file);
            assert copy.background == new HubLook().background && copy.opacity == new HubLook().opacity && !copy.blur : "The old standard look moves on, other choices stay";
            assert copy.openingMotion && !copy.reducedMotion : "Files from before these switches get their defaults";
            Files.writeString(file, "{\"background\":2764601,\"opacity\":0.5,\"cornerRadius\":4.0,\"outlineStrength\":1.0}");
            assert HubLook.load(file).background == 0x2A2F39 && HubLook.load(file).opacity == .5f : "A look someone chose stays";
            copy.reducedMotion = true;
            copy.openingMotion = false;
            copy.save(file);
            assert HubLook.load(file).reducedMotion && !HubLook.load(file).openingMotion;
            copy.reset();
            assert copy.reducedMotion && copy.openingMotion : "Resetting the look never turns motion back on";
            look.reset();
            HubLook standard = new HubLook();
            assert look.background == standard.background && look.cornerRadius == standard.cornerRadius && look.cosmeticsPerRow == standard.cosmeticsPerRow;
            assert look.size == HubLook.Size.NORMAL && look.opacity == (dev.felle.visuals.Combined.FCLIENT ? .66f : .72f) && look.accentMode == HubLook.AccentMode.MODULE;
            System.out.println("Hub appearance persistence and recovery passed");
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
