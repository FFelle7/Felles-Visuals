package dev.felle.visuals.music.playback;

import dev.felle.visuals.music.config.MusicSourcePreference;
import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSourceKind;
import java.util.List;

/**
 * Picks the session to follow. Playing beats paused; the current choice is sticky so two players do
 * not fight; paused sessions only qualify if they were followed before or look like music (have an
 * artist), which keeps paused video tabs and app notifications from taking over the HUD.
 */
public final class SessionSelector {
    public record Selection(MediaSession session, String status) {}

    private String selectedId;

    public void reset() { selectedId = null; }

    public Selection select(List<MediaSession> sessions, MusicSourcePreference preference) {
        MediaSession best = null;
        int bestScore = Integer.MIN_VALUE;
        MediaSession otherPlaying = null;
        for (MediaSession session : sessions) {
            if (!session.hasTrack() || !session.status().isActive()) continue;
            if (!preference.accepts(session.kind())) {
                if (session.status().isPlaying() && otherPlaying == null) otherPlaying = session;
                continue;
            }
            boolean sticky = session.id().equals(selectedId);
            if (!session.status().isPlaying() && !sticky && session.artist().isEmpty()) continue;
            int score = (session.status().isPlaying() ? 1000 : 0)
                    + (sticky ? 300 : 0)
                    + (session.artist().isEmpty() ? 0 : 200)
                    + (session.kind() == MediaSourceKind.SPOTIFY ? 60 : session.kind() == MediaSourceKind.BROWSER ? 20 : 0)
                    + (session.systemCurrent() ? 40 : 0);
            if (score > bestScore) { best = session; bestScore = score; }
        }
        selectedId = best == null ? null : best.id();
        if (best != null) return new Selection(best, best.appLabel() + (best.status().isPlaying() ? " · playing" : " · paused"));
        if (preference == MusicSourcePreference.AUTOMATIC)
            return new Selection(null, sessions.isEmpty() ? "No media apps detected" : "No music playing");
        String status = preference.label + " not detected";
        return new Selection(null, otherPlaying == null ? status : status + " (" + otherPlaying.appLabel() + " is playing)");
    }
}
