package dev.felle.visuals.ui.control;

import dev.felle.visuals.music.MusicVisualizerClient;
import dev.felle.visuals.ui.Glass;
import java.util.Locale;
import net.minecraft.client.gui.Font;

/** Current media session and elapsed time from the same snapshot used by the music HUD. */
public final class NowPlayingControl extends GlassControl {
    @Override public float preferredWidth(Font font) { return 600; }
    @Override public float preferredHeight() { return 62; }

    @Override protected void draw(UiContext ui) {
        var playback = MusicVisualizerClient.snapshot();
        int accent = 0xFF000000 | ui.accent();
        Glass.gradient(ui.g(), x, y + 5, 48, 48, 8, ui.c(0x80472D6C), ui.c(0x80324D70));
        Glass.image(ui.g(), Glass.ICON_MUSIC, x + 12, y + 17, 24, 24, ui.c(accent));
        float left = x + 58, width = w - 58;
        if (!MusicVisualizerClient.config().enabled) {
            ui.text(ui.fit("Track detection is off", width), left, y + 13, UiContext.TEXT);
            ui.text(ui.fit("Use the switch above to start.", width), left, y + 27, UiContext.TEXT_DIM);
            return;
        }
        if (!playback.hasTrack()) {
            ui.text(ui.fit("No track detected", width), left, y + 13, UiContext.TEXT);
            ui.text(ui.fit(playback.sourceStatus(), width), left, y + 27, UiContext.TEXT_DIM);
            return;
        }
        var track = playback.track();
        ui.text(ui.fit(track.title(), width), left, y + 4, UiContext.TEXT);
        ui.text(ui.fit(track.artist(), width), left, y + 17, UiContext.TEXT_DIM);
        long elapsed = Math.max(0, playback.positionAt(System.nanoTime()));
        long duration = track.durationMs();
        if (duration > 0) {
            Glass.rect(ui.g(), left, y + 34, width, 3, 1.5f, ui.c(0x32FFFFFF));
            Glass.rect(ui.g(), left, y + 34, width * Math.clamp((float) elapsed / duration, 0, 1), 3, 1.5f, ui.c(accent));
        }
        String time = duration > 0 ? clock(elapsed) + " / " + clock(duration) : clock(elapsed);
        ui.text(ui.fit((playback.playing() ? "Playing" : "Paused") + "  " + time, width), left, y + 44, UiContext.TEXT_DIM);
    }

    private static String clock(long millis) {
        long seconds = millis / 1000;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
