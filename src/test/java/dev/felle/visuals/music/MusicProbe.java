package dev.felle.visuals.music;

import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSessionProvider;
import dev.felle.visuals.music.media.MediaSessionProviders;
import java.util.List;

/**
 * Live diagnostic: ./gradlew musicProbe [-PprobeArgs="seconds"]
 * Lyrics coverage: ./gradlew musicProbe -PprobeArgs="lyrics songs.txt" (lines "title|artist|durationMs"),
 * comparing LRCLIB alone with LRCLIB plus the NetEase fallback.
 */
public final class MusicProbe {
    public static void main(String[] args) throws Exception {
        if (args.length > 1 && args[0].equals("lyrics")) { lyrics(java.nio.file.Path.of(args[1])); return; }
        int seconds = args.length > 0 ? Integer.parseInt(args[0]) : 6;
        try (MediaSessionProvider provider = MediaSessionProviders.create()) {
            System.out.println("Provider supported=" + provider.isSupported() + " status=" + provider.status());
            long end = System.currentTimeMillis() + seconds * 1000L;
            while (System.currentTimeMillis() < end) {
                long t0 = System.nanoTime();
                List<MediaSession> sessions = provider.poll();
                long micros = (System.nanoTime() - t0) / 1000;
                System.out.println("--- poll " + micros + "us, " + sessions.size() + " session(s); " + provider.status());
                for (MediaSession s : sessions) {
                    long age = s.positionUpdatedEpochMs() == 0 ? -1 : System.currentTimeMillis() - s.positionUpdatedEpochMs();
                    System.out.printf("  [%s] %s app=%s kind=%s current=%s%n    \"%s\" by \"%s\" album \"%s\"%n    pos=%dms dur=%dms updated %dms ago rate=%.2f timeline=%s%n",
                            s.status(), s.id(), s.appLabel(), s.kind(), s.systemCurrent(), s.title(), s.artist(), s.album(),
                            s.positionMs(), s.durationMs(), age, s.playbackRate(), s.timelineAvailable());
                }
                Thread.sleep(1000);
            }
            for (MediaSession s : provider.poll())
                System.out.println("artwork " + s.id() + ": " + provider.readArtwork(s.id()).map(b -> b.length + " bytes").orElse("none"));
        }
    }

    private static void lyrics(java.nio.file.Path list) throws Exception {
        var transport = dev.felle.visuals.music.lyrics.LrclibClient.jdkTransport("FellesVisuals probe");
        var cacheA = java.nio.file.Files.createTempDirectory("probe-lrclib-"); var cacheB = java.nio.file.Files.createTempDirectory("probe-both-");
        int onlyA = 0, both = 0, total = 0;
        try (var lrclib = new dev.felle.visuals.music.lyrics.LyricsService(new dev.felle.visuals.music.lyrics.LrclibClient(transport),
                     new dev.felle.visuals.music.lyrics.LyricsCache(cacheA, 64, 64, 60_000, System::currentTimeMillis), System::currentTimeMillis, Thread::sleep);
             var combined = new dev.felle.visuals.music.lyrics.LyricsService(new dev.felle.visuals.music.lyrics.LrclibClient(transport),
                     new dev.felle.visuals.music.lyrics.NeteaseClient(transport),
                     new dev.felle.visuals.music.lyrics.LyricsCache(cacheB, 64, 64, 60_000, System::currentTimeMillis), System::currentTimeMillis, Thread::sleep)) {
            for (String line : java.nio.file.Files.readAllLines(list)) {
                String[] f = line.split("\\|");
                if (f.length < 3) continue;
                var query = new dev.felle.visuals.music.lyrics.TrackQuery(f[0], f[1], "", Long.parseLong(f[2].strip()));
                var a = lrclib.lookup(query).get();
                var b = combined.lookup(query).get();
                total++;
                if (a.hasLyrics()) onlyA++;
                if (b.hasLyrics()) both++;
                System.out.printf("%-58s LRCLIB: %-34s with NetEase: %s%n", "\"" + f[0] + "\" " + f[1], a.detail(), b.detail());
            }
        }
        System.out.printf("Synced lyrics: LRCLIB %d/%d, LRCLIB + NetEase %d/%d%n", onlyA, total, both, total);
    }
}
