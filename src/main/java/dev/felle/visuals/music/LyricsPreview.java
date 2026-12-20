package dev.felle.visuals.music;

import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LrcParser;
import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.media.MediaSourceKind;
import dev.felle.visuals.music.media.PlaybackStatus;
import dev.felle.visuals.music.playback.MusicTrack;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.playback.TimingSource;

/** Local typography preview. No player, cache writes or lyric requests. */
final class LyricsPreview {
    private static final MusicTrack TRACK = new MusicTrack("preview", MediaSourceKind.OTHER, "FClient", "Afterglow", "FClient", "", 12000);
    private static final LyricsResult LINES = new LyricsResult(LyricsResult.Status.SYNCED, LrcParser.parse("""
            [00:00.00]<00:00.00>We <00:00.44>chased <00:01.08>the <00:01.41>sunrise
            [00:02.76]<00:02.76>past <00:03.33>the <00:03.66>last <00:04.25>train
            [00:05.67]<00:05.67>Streetlights <00:06.18>lit <00:06.88>our <00:07.29>way
            [00:08.61]<00:08.61>still <00:09.10>running <00:09.84>through <00:10.20>the <00:10.60>rain
            [00:12.00]
            """), "");
    final MusicVisualizerConfig settings;
    final PlaybackSnapshot track;
    final Object world;

    LyricsPreview(MusicVisualizerConfig source, Object world, long now) {
        this.world = world;
        settings = source.copy();
        settings.enabled = settings.showLyrics = settings.worldLyrics = true;
        settings.timingOffsetMs = 0;
        track = new PlaybackSnapshot(TRACK, PlaybackStatus.PLAYING, 0, now, 1, TimingSource.REPORTED, -now, 0, LINES, "", "");
    }
}
