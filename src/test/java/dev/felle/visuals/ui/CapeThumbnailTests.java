package dev.felle.visuals.ui;

import dev.felle.visuals.cosmetics.CapeThumbnails;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Queue;

/** A cape that is renamed, deleted or replaced while its preview is still being made must not leave the old preview behind. */
public final class CapeThumbnailTests {
    public static void main(String[] args) throws Exception {
        UiHarness.ready();
        Path folder = Files.createTempDirectory("cape-thumbnails");
        Path file = Files.writeString(folder.resolve("gone.png"), "not a picture"), other = folder.resolve("other.png");
        CapeThumbnails.get(file);
        CapeThumbnails.forget(file);
        Queue<?> finished = field("UPLOADS");
        for (int i = 0; i < 500 && finished.isEmpty(); i++) Thread.sleep(10);
        assert !finished.isEmpty() : "the old request finished";
        CapeThumbnails.get(other);
        assert !CapeThumbnailTests.<Map<Path, ?>>field("READY").containsKey(file) : "a forgotten cape came back";
        // A normal request still ends up in the list.
        for (int i = 0; i < 500 && CapeThumbnails.get(other) == null; i++) Thread.sleep(10);
        assert CapeThumbnails.get(other).label().equals("Unreadable");
        System.out.println("CapeThumbnailTests passed");
        System.out.flush();
        Runtime.getRuntime().halt(0);
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(String name) throws Exception {
        var field = CapeThumbnails.class.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(null);
    }
}
