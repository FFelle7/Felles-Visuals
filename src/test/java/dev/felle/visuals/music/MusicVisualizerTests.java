package dev.felle.visuals.music;

import dev.felle.visuals.music.config.MusicSourcePreference;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LrcParser;
import dev.felle.visuals.music.lyrics.LrclibClient;
import dev.felle.visuals.music.lyrics.NeteaseClient;
import dev.felle.visuals.music.lyrics.LrclibRecord;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.Lyrics;
import dev.felle.visuals.music.lyrics.LyricsCache;
import dev.felle.visuals.music.lyrics.LyricsMatcher;
import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.lyrics.LyricsService;
import dev.felle.visuals.music.lyrics.LyricsfileParser;
import dev.felle.visuals.music.lyrics.TrackQuery;
import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSessionProvider;
import dev.felle.visuals.music.media.MediaSourceKind;
import dev.felle.visuals.music.media.PlaybackStatus;
import dev.felle.visuals.music.playback.PlaybackClock;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.playback.SessionSelector;
import dev.felle.visuals.music.playback.TimingSource;
import dev.felle.visuals.music.render.LyricsAnimator;
import dev.felle.visuals.music.render.LyricsEnergy;
import dev.felle.visuals.music.render.LyricsTimeline;
import dev.felle.visuals.music.render.LyricsVisibility;
import dev.felle.visuals.music.render.WordPose;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsMode;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/** Dependency-light executable tests for the music visualizer; run with ./gradlew musicTest. */
public final class MusicVisualizerTests {
    private static int passed;

    public static void main(String[] args) throws Exception {
        run("LRC line parsing", MusicVisualizerTests::lrcLines);
        run("LRC enhanced word tags", MusicVisualizerTests::lrcWords);
        run("LRC offset and malformed input", MusicVisualizerTests::lrcOffsetAndMalformed);
        run("Lyricsfile word timing", MusicVisualizerTests::lyricsfileWords);
        run("Lyricsfile rejects junk", MusicVisualizerTests::lyricsfileJunk);
        run("Lyrics line lookup", MusicVisualizerTests::lineLookup);
        run("Track metadata clean-up", MusicVisualizerTests::trackQuery);
        run("Match validation", MusicVisualizerTests::matcher);
        run("Lyrics result selection", MusicVisualizerTests::resultSelection);
        run("Lyrics cache", MusicVisualizerTests::cache);
        run("Lyrics service lookup flow", MusicVisualizerTests::service);
        run("Lyrics service rate limit", MusicVisualizerTests::serviceRateLimit);
        run("Cancel during lyrics throttle", MusicVisualizerTests::cancelWaitingLookup);
        run("NetEase lyrics source", MusicVisualizerTests::netease);
        run("Lyrics service NetEase fallback", MusicVisualizerTests::serviceNeteaseFallback);
        run("Playback clock", MusicVisualizerTests::clock);
        run("Session selection", MusicVisualizerTests::selector);
        run("Source classification", MusicVisualizerTests::classification);
        run("Config persistence", MusicVisualizerTests::config);
        run("Provider factory off Windows", MusicVisualizerTests::providerFactory);
        run("Manager pipeline", MusicVisualizerTests::manager);
        run("Disable music during lookup", () -> cancelActiveLookup(true));
        run("Disable lyrics during lookup", () -> cancelActiveLookup(false));
        run("Animation presets", MusicVisualizerTests::animation);
        run("Lyric visibility levels", MusicVisualizerTests::visibility);
        run("Lyric music reaction", MusicVisualizerTests::energy);
        System.out.println("Music visualizer tests passed: " + passed);
    }

    interface Test { void run() throws Exception; }

    private static void run(String name, Test test) throws Exception {
        try { test.run(); passed++; }
        catch (Throwable failure) { System.err.println("FAILED: " + name); throw failure; }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    // ---- lyrics parsing -------------------------------------------------------------------------

    private static void lrcLines() {
        Lyrics lyrics = LrcParser.parse("[ar:Someone]\n[00:13.13] Yeah\n[00:16.56] ♪\n[00:27.1]I've been tryna call\n[01:02.345][01:30.00]Chorus line\n\n[02:00.00]\n");
        List<LyricLine> lines = lyrics.lines();
        check(lines.size() == 6, "line count " + lines.size());
        check(lines.get(0).startMs() == 13_130 && lines.get(0).text().equals("Yeah"), "first line");
        check(lines.get(2).startMs() == 27_100, "one-digit fraction is tenths");
        check(lines.get(3).startMs() == 62_345 && lines.get(4).startMs() == 90_000, "repeated tags expand and sort");
        check(lines.get(3).text().equals("Chorus line"), "repeated tag text");
        check(lines.get(0).endMs() == 16_560, "end is next start");
        check(lines.get(5).isBreak() && lines.get(5).endMs() == -1, "trailing empty line is an open break");
        check(!lyrics.wordTimed() && lines.get(2).words().size() == 4 && !lines.get(2).words().get(0).timed(), "untimed words");
    }

    private static void lrcWords() {
        Lyrics lyrics = LrcParser.parse("[00:01.00]<00:01.00>Hello <00:01.50>beau<00:01.80>ti<00:02.00>ful <00:02.60>world<00:03.20>\n[00:04.00]next");
        LyricLine line = lyrics.lines().getFirst();
        check(lyrics.wordTimed() && line.wordTimed(), "word timed");
        check(line.words().size() == 5, "word count " + line.words());
        check(line.words().get(1).text().equals("beau") && !line.words().get(1).joinsPrevious(), "syllable start");
        check(line.words().get(2).joinsPrevious() && line.words().get(3).joinsPrevious(), "syllables join");
        check(line.words().get(2).startMs() == 1800 && line.words().get(2).endMs() == 2000, "syllable timing");
        check(line.words().get(4).endMs() == 3200, "trailing tag ends last word");
        check(line.text().equals("Hello beautiful world"), "plain text " + line.text());
    }

    private static void lrcOffsetAndMalformed() {
        Lyrics shifted = LrcParser.parse("[offset:+500]\n[00:10.00]a\n[00:00.20]b");
        check(shifted.lines().get(0).startMs() == 0 && shifted.lines().get(1).startMs() == 9500, "offset shifts earlier and clamps");
        check(LrcParser.parse("not lyrics\n[xx:yy]bad\n").lines().isEmpty(), "garbage ignored");
        check(LrcParser.parse(null).lines().isEmpty() && LrcParser.parse("  ").isEmpty(), "empty");
    }

    private static void lyricsfileWords() {
        String yaml = """
                version: '1.0'
                metadata:
                  title: Test Song
                  artist: Test Artist
                  offset_ms: 100
                  instrumental: false
                lines:
                - text: Hello world
                  start_ms: 1100
                  end_ms: 2600
                  words:
                  - text: 'Hello '
                    start_ms: 1100
                    end_ms: 1500
                  - text: "wor"
                    start_ms: 1600
                  - text: ld
                    start_ms: 1900
                - text: ''
                  start_ms: 2600
                - text: Plain line
                  start_ms: 4100
                plain: |
                  Hello world

                  Plain line
                """;
        Lyrics lyrics = LyricsfileParser.parse(yaml);
        check(lyrics.lines().size() == 3, "lines " + lyrics.lines().size());
        LyricLine first = lyrics.lines().getFirst();
        check(first.wordTimed() && first.startMs() == 1000 && first.endMs() == 2500, "offset applied " + first);
        check(first.words().size() == 3 && first.words().get(0).endMs() == 1400, "words " + first.words());
        check(first.words().get(2).joinsPrevious() && !first.words().get(1).joinsPrevious(), "syllable join");
        check(first.words().get(2).endMs() == 2500, "last word ends at line end");
        check(lyrics.lines().get(1).isBreak(), "empty line is a break");
        check(!lyrics.lines().get(2).wordTimed() && lyrics.lines().get(2).words().size() == 2, "line-timed line");
        // Compact style with indented sequences, as user uploads may use.
        Lyrics compact = LyricsfileParser.parse("metadata:\n  instrumental: false\nlines:\n  - text: Hi there\n    start_ms: 500\n    words:\n      - text: \"Hi \"\n        start_ms: 500\n      - text: there\n        start_ms: 800\n");
        check(compact.wordTimed() && compact.lines().getFirst().words().get(1).startMs() == 800, "indented sequences");
    }

    private static void lyricsfileJunk() {
        for (String junk : List.of("", "lines: [ {text: a} ]", "- a\n- b", "lines:\n- text: a\n", "metadata:\n\tbad: 1\nlines: []"))
            try { LyricsfileParser.parse(junk); throw new AssertionError("accepted: " + junk); }
            catch (IllegalArgumentException expected) { /* fall back to LRC */ }
    }

    private static void lineLookup() {
        Lyrics lyrics = LrcParser.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c");
        check(lyrics.lineIndexAt(0) == -1 && lyrics.lineIndexAt(1000) == 0 && lyrics.lineIndexAt(4999) == 0, "first");
        check(lyrics.lineIndexAt(5000) == 1 && lyrics.lineIndexAt(60_000) == 2, "later");
        // Display timing: a line never outlives the next line's start; long gaps hide it after a hold.
        Lyrics gaps = LrcParser.parse("[00:01.00]one two\n[00:01.80]fast\n[00:10.00]after a long gap\n[00:40.00]\n[00:45.00]end");
        check(LyricsTimeline.activeLine(gaps, 1500) == 0 && LyricsTimeline.activeLine(gaps, 1800) == 1, "fast line handover");
        check(LyricsTimeline.activeLine(gaps, 9000) == -1, "hidden during long gap");
        check(LyricsTimeline.activeLine(gaps, 41_000) == -1, "empty line is a break");
        check(LyricsTimeline.activeLine(gaps, 500) == -1, "intro");
        check(LyricsTimeline.upcomingLine(gaps, 5000) == 2 && LyricsTimeline.upcomingLine(gaps, 2000) == -1, "preview lead");
        check(LyricsTimeline.upcomingLine(gaps, 41_000) == 4, "preview skips breaks");
    }

    // ---- lookup and matching --------------------------------------------------------------------

    private static void trackQuery() {
        check(TrackQuery.cleanTitle("Blinding Lights (Official Video)").equals("Blinding Lights"), "official video");
        check(TrackQuery.cleanTitle("Song [Lyric Video] | Live at X").equals("Song"), "lyric video + pipe");
        check(TrackQuery.cleanTitle("Song (feat. Someone)").equals("Song"), "feat brackets");
        check(TrackQuery.cleanTitle("Song (Acoustic)").equals("Song (Acoustic)"), "keeps meaningful brackets");
        // Spotify's version suffixes: LRCLIB lists these songs under their plain titles.
        check(TrackQuery.cleanTitle("Here Comes the Sun - Remastered 2009").equals("Here Comes the Sun"), "dash remaster");
        check(TrackQuery.cleanTitle("Song - 2015 Remaster").equals("Song"), "dash year remaster");
        check(TrackQuery.cleanTitle("Song - Live").equals("Song") && TrackQuery.cleanTitle("Song - Radio Edit").equals("Song"), "dash live / edit");
        check(TrackQuery.cleanTitle("Song - From \"Some Film\"").equals("Song"), "dash from film");
        check(TrackQuery.cleanTitle("Song (2011 Remastered Version)").equals("Song"), "bracket remaster");
        check(TrackQuery.cleanTitle("Anti-Hero").equals("Anti-Hero") && TrackQuery.cleanTitle("Song - Part 2").equals("Song - Part 2"), "keeps real dashes");
        check(TrackQuery.cleanArtist("The Weeknd - Topic").equals("The Weeknd"), "topic channel");
        check(TrackQuery.primaryArtist("Calvin Harris, Dua Lipa").equals("Calvin Harris"), "primary artist");
        check(TrackQuery.primaryArtist("Simon & Garfunkel").equals("Simon"), "split on & (variant only)");
        check(TrackQuery.compareForm("Beyoncé – Halo!").equals("beyonce halo"), "compare form");
        List<TrackQuery> variants = new TrackQuery("Daft Punk - One More Time (Official Video)", "SomeUploader", "", 320_000).variants();
        check(variants.getLast().artist().equals("Daft Punk") && variants.getLast().title().equals("One More Time"), "dash split last " + variants);
        List<TrackQuery> noArtist = new TrackQuery("Daft Punk - One More Time", "", "", 0).variants();
        check(noArtist.size() == 1 && noArtist.getFirst().artist().equals("Daft Punk"), "no-artist uses split");
        check(new TrackQuery("Song", "Artist", "Album", 1000).variants().getFirst().album().equals("Album"), "raw first");
        List<TrackQuery> vevo = new TrackQuery("The Weeknd - Blinding Lights (Official Video)", "TheWeekndVEVO", "", 263_000).variants();
        check(vevo.getFirst().artist().equals("The Weeknd") && vevo.getFirst().title().equals("Blinding Lights"), "channel uploader splits first " + vevo);
        List<TrackQuery> own = new TrackQuery("Daft Punk - One More Time", "Daft Punk", "", 320_000).variants();
        check(own.getFirst().title().equals("One More Time"), "artist's own upload splits first " + own);
        check(TrackQuery.cleanTitle("Song (prod. by Someone) [Free Download]").equals("Song"), "prod + free download");
        check(TrackQuery.cleanTitle("Song #shorts #fyp").equals("Song"), "hashtags");
        check(TrackQuery.cleanTitle("Here Comes the Sun - Remastered 2009").equals("Here Comes the Sun"), "spotify still cleaned");
        check(new TrackQuery("Song (Official Audio)", "The Weeknd - Topic", "", 0).cacheKey()
                .equals(new TrackQuery("Song", "The Weeknd", "Album", 5).cacheKey()), "cache key normalizes");
    }

    private static LrclibRecord record(String title, String artist, double duration, String synced) {
        return new LrclibRecord(1, title, artist, "", duration, false, false, synced == null ? "" : "plain", synced == null ? "" : synced, "");
    }

    private static void matcher() {
        TrackQuery query = new TrackQuery("Blinding Lights", "The Weeknd", "", 200_000);
        check(LyricsMatcher.score(query, record("Blinding Lights", "The Weeknd", 201, "[00:01.00]x")) > 0.8, "exact");
        check(LyricsMatcher.score(query, record("Blinding Lights", "The Weeknd", 210, "[00:01.00]x")) < 0, "duration mismatch");
        check(LyricsMatcher.score(query, record("Save Your Tears", "The Weeknd", 200, "[00:01.00]x")) < 0, "other song");
        check(LyricsMatcher.score(query, record("Blinding Lights", "Some Cover Band", 200, "[00:01.00]x")) < 0, "other artist");
        check(LyricsMatcher.score(query, record("Blinding Lights", "The Weeknd & Rosalía", 200, "[00:01.00]x")) > 0, "remix credit");
        check(LyricsMatcher.score(new TrackQuery("Blinding Lights", "", "", 0), record("Blinding Lights", "X", 200, "s")) < 0, "no artist no duration");
        LrclibRecord synced = record("Blinding Lights", "The Weeknd", 200, "[00:01.00]x");
        LrclibRecord plain = record("Blinding Lights", "The Weeknd", 200, null);
        check(LyricsMatcher.best(query, List.of(plain, synced)).orElseThrow() == synced, "prefers synced");
    }

    private static void resultSelection() {
        LrclibRecord instrumental = new LrclibRecord(1, "t", "a", "", 100, true, false, "", "", "");
        check(LyricsResult.fromRecord(instrumental).status() == LyricsResult.Status.INSTRUMENTAL, "instrumental");
        LrclibRecord plain = new LrclibRecord(1, "t", "a", "", 100, false, false, "Some words", "", "");
        LyricsResult unsynced = LyricsResult.fromRecord(plain);
        check(unsynced.status() == LyricsResult.Status.UNSYNCED_ONLY && unsynced.lyrics() == null, "plain lyrics never get invented timing");
        LrclibRecord brokenYaml = new LrclibRecord(1, "t", "a", "", 100, false, true, "x", "[00:01.00]fallback", "lines: [oops]");
        LyricsResult fallback = LyricsResult.fromRecord(brokenYaml);
        check(fallback.hasLyrics() && fallback.lyrics().lines().getFirst().text().equals("fallback"), "bad lyricsfile falls back to LRC");
        LrclibRecord words = new LrclibRecord(1, "t", "a", "", 100, false, true, "x", "[00:01.00]Hi",
                "lines:\n- text: Hi\n  start_ms: 1000\n  words:\n  - text: Hi\n    start_ms: 1000\n");
        check(LyricsResult.fromRecord(words).lyrics().wordTimed(), "word sync preferred");
    }

    private static void cache() throws Exception {
        Path directory = tempDir("cache");
        try {
            AtomicLong now = new AtomicLong(1_000_000);
            LyricsCache cache = new LyricsCache(directory, 2, 3, 60_000, now::get);
            LrclibRecord synced = record("Song", "Artist", 200, "[00:01.00]x");
            cache.putFound("a|song", 200_000, synced);
            check(cache.get("a|song", 201_000).isPresent(), "hit within tolerance");
            check(cache.get("a|song", 230_000).isEmpty(), "different version misses");
            cache.putMissing("b|missing", 100_000);
            check(cache.get("b|missing", 100_000).orElseThrow().record() == null, "negative entry");
            now.addAndGet(61_000);
            check(cache.get("b|missing", 100_000).isEmpty(), "negative entry expires");
            check(cache.get("a|song", 200_000).isPresent(), "positive entry persists");
            LyricsCache reloaded = new LyricsCache(directory, 2, 3, 60_000, now::get);
            check(reloaded.get("a|song", 200_000).orElseThrow().record().syncedLyrics().equals("[00:01.00]x"), "disk round trip");
            for (int i = 0; i < 40; i++) reloaded.putFound("k" + i, 1000, synced);
            try (Stream<Path> files = Files.list(directory)) { check(files.count() <= 3 + 16, "disk cache is bounded"); }
            Files.writeString(directory.resolve("garbage.json"), "{not json");
            check(reloaded.get("zzz", 0).isEmpty(), "unknown key misses");
        } finally {
            deleteTree(directory);
        }
    }

    private static final String NETEASE_SEARCH = "{\"code\":200,\"result\":{\"songs\":["
            + "{\"id\":11,\"name\":\"Blinding Lights (Live)\",\"artists\":[{\"name\":\"The Weeknd\"}],\"album\":{\"name\":\"Live\"},\"duration\":253000},"
            + "{\"id\":22,\"name\":\"Blinding Lights\",\"artists\":[{\"name\":\"The Weeknd\"}],\"album\":{\"name\":\"After Hours\"},\"duration\":200040}]}}";
    private static final String NETEASE_LYRIC = "{\"code\":200,"
            + "\"lrc\":{\"lyric\":\"[00:00.000] 作词 : Max Martin\\n[00:01.000] Producer: X\\n[00:27.244]I've been tryna call\\n\"},"
            + "\"yrc\":{\"lyric\":\"{\\\"t\\\":0,\\\"c\\\":[{\\\"tx\\\":\\\"作曲: \\\"}]}\\n"
            + "[27360,1290](27360,240,0)I've (27600,90,0)been (27690,360,0)tryna (28050,600,0)call\\n"
            + "[30150,2610](30150,240,0)beau(30390,210,0)ti(30600,120,0)ful\\n"
            + "[33000,500](33000,500,0)Yeah\\n\"}}";

    private static void netease() throws Exception {
        FakeTransport transport = new FakeTransport(uri -> {
            if (uri.getPath().endsWith("/search/get")) return new LrclibClient.Response(200, NETEASE_SEARCH, 0);
            if (uri.getRawQuery().contains("id=22")) return new LrclibClient.Response(200, NETEASE_LYRIC, 0);
            if (uri.getRawQuery().contains("id=33"))
                return new LrclibClient.Response(200, "{\"code\":200,\"lrc\":{\"lyric\":\"[00:00.00]纯音乐，请欣赏\"}}", 0);
            return new LrclibClient.Response(200, "{\"code\":200,\"uncollected\":true,\"lrc\":{\"lyric\":\"\"}}", 0);
        });
        NeteaseClient client = new NeteaseClient(transport);
        List<LrclibRecord> songs = client.search("Blinding Lights", "The Weeknd");
        check(songs.size() == 2 && songs.get(1).id() == -22 && songs.get(1).source().equals("NetEase"), "search records " + songs);
        check(Math.abs(songs.get(1).duration() - 200.04) < 0.001 && songs.get(1).artistName().equals("The Weeknd"), "search fields");
        LrclibRecord record = client.lyrics(songs.get(1)).orElseThrow();
        LyricsResult result = LyricsResult.fromRecord(record);
        check(result.hasLyrics() && result.detail().equals("Word-synced lyrics · NetEase"), "word-synced from yrc " + result.detail());
        List<LyricLine> lines = result.lyrics().lines();
        check(lines.getFirst().startMs() == 27_360 && lines.getFirst().text().equals("I've been tryna call"), "credits skipped, first line " + lines.getFirst());
        check(lines.getFirst().words().size() == 4 && lines.getFirst().words().get(1).startMs() == 27_600
                && lines.getFirst().words().get(1).endMs() == 27_690, "word timing " + lines.getFirst().words());
        LyricLine syllables = lines.get(1);
        check(syllables.text().equals("beautiful") && syllables.words().get(1).joinsPrevious(), "syllables join " + syllables);
        check(client.lyrics(new LrclibRecord(-33, "Calm", "Nobody", "", 100, false, false, "", "", "")).orElseThrow().instrumental(), "pure music");
        check(client.lyrics(new LrclibRecord(-44, "Gone", "Nobody", "", 100, false, false, "", "", "")).isEmpty(), "uncollected");
        FakeTransport refused = new FakeTransport(uri -> new LrclibClient.Response(200, "{\"code\":-460,\"msg\":\"Cheating\"}", 0));
        boolean threw = false;
        try { new NeteaseClient(refused).search("Song", "Artist"); } catch (java.io.IOException expected) { threw = true; }
        check(threw, "body-level refusal is an error");
    }

    private static void serviceNeteaseFallback() throws Exception {
        Path directory = tempDir("netease");
        AtomicLong now = new AtomicLong(0);
        FakeTransport lrclib = new FakeTransport(uri -> uri.getPath().endsWith("/search")
                ? new LrclibClient.Response(200, "[]", 0) : new LrclibClient.Response(404, "{\"statusCode\":404}", 0));
        FakeTransport netease = new FakeTransport(uri -> uri.getPath().endsWith("/search/get")
                ? new LrclibClient.Response(200, NETEASE_SEARCH, 0)
                : uri.getRawQuery().contains("id=22") ? new LrclibClient.Response(200, NETEASE_LYRIC, 0)
                : new LrclibClient.Response(200, "{\"code\":200,\"uncollected\":true}", 0));
        try (LyricsService service = new LyricsService(new LrclibClient(lrclib), new NeteaseClient(netease),
                new LyricsCache(directory, 8, 8, 60_000, now::get), now::get, millis -> now.addAndGet(millis))) {
            LyricsResult result = service.lookup(new TrackQuery("Blinding Lights", "The Weeknd", "After Hours", 200_000)).get();
            check(result.hasLyrics() && result.detail().endsWith("NetEase"), "NetEase fills the gap " + result);
            check(netease.requests.size() == 2 && netease.requests.get(1).contains("id=22"), "live version rejected by duration " + netease.requests);
            int before = netease.requests.size();
            check(service.lookup(new TrackQuery("Blinding Lights", "The Weeknd", "", 200_000)).get().detail().endsWith("NetEase"), "cached with its source");
            check(netease.requests.size() == before, "cache avoids NetEase repeats");
        } finally {
            deleteTree(directory);
        }
        // An LRCLIB outage (HTTP 502) falls through to NetEase instead of failing the song.
        Path third = tempDir("lrclib-down");
        try (LyricsService service = new LyricsService(new LrclibClient(uri -> new LrclibClient.Response(502, "Bad Gateway", 0)),
                new NeteaseClient(netease), new LyricsCache(third, 8, 8, 60_000, now::get), now::get, millis -> now.addAndGet(millis))) {
            check(service.lookup(new TrackQuery("Blinding Lights", "The Weeknd", "", 200_000)).get().detail().endsWith("NetEase"), "outage falls back");
            check(service.lookup(new TrackQuery("Blinding Lights", "The Weeknd", "", 200_000)).get().hasLyrics(), "fallback hit cached");
        } finally {
            deleteTree(third);
        }
        // A NetEase outage must not stop LRCLIB answers or back it off.
        Path second = tempDir("netease-down");
        try (LyricsService service = new LyricsService(new LrclibClient(uri -> new LrclibClient.Response(404, "{}", 0)),
                new NeteaseClient(uri -> { throw new java.io.IOException("offline"); }),
                new LyricsCache(second, 8, 8, 60_000, now::get), now::get, millis -> now.addAndGet(millis))) {
            check(service.lookup(new TrackQuery("Missing", "Nobody", "", 100_000)).get().status() == LyricsResult.Status.NOT_FOUND, "outage is a miss");
        } finally {
            deleteTree(second);
        }
    }

    private static final class FakeTransport implements LrclibClient.Transport {
        final List<String> requests = new ArrayList<>();
        final java.util.function.Function<URI, LrclibClient.Response> handler;
        FakeTransport(java.util.function.Function<URI, LrclibClient.Response> handler) { this.handler = handler; }
        @Override public LrclibClient.Response get(URI uri) {
            requests.add(uri.getPath() + "?" + uri.getRawQuery());
            return handler.apply(uri);
        }
    }

    private static String json(LrclibRecord record) { return record.toJson().toString(); }

    private static void service() throws Exception {
        Path directory = tempDir("service");
        AtomicLong now = new AtomicLong(0);
        List<Long> sleeps = new ArrayList<>();
        LrclibRecord hit = record("Blinding Lights", "The Weeknd", 200, "[00:01.00]Yeah");
        FakeTransport transport = new FakeTransport(uri -> {
            String query = uri.getRawQuery();
            if (uri.getPath().endsWith("/get") && query.contains("track_name=Blinding+Lights&artist_name=The+Weeknd&duration=200"))
                return new LrclibClient.Response(200, json(hit), 0);
            if (uri.getPath().endsWith("/search")) return new LrclibClient.Response(200, "[]", 0);
            return new LrclibClient.Response(404, "{\"statusCode\":404}", 0);
        });
        try (LyricsService service = new LyricsService(new LrclibClient(transport), new LyricsCache(directory, 8, 8, 60_000, now::get),
                now::get, millis -> { sleeps.add(millis); now.addAndGet(millis); })) {
            LyricsResult result = service.lookup(new TrackQuery("Blinding Lights (Official Video)", "The Weeknd - Topic", "", 200_400)).get();
            check(result.hasLyrics(), "found via cleaned variant: " + result);
            check(transport.requests.size() == 3, "raw miss, cleaned hit, word-sync search " + transport.requests);
            check(transport.requests.getFirst().contains("Official+Video"), "raw metadata tried first");
            check(sleeps.size() == 2 && sleeps.stream().allMatch(ms -> ms > 0 && ms <= 1000), "requests are spaced " + sleeps);
            int before = transport.requests.size();
            check(service.lookup(new TrackQuery("Blinding Lights", "The Weeknd", "", 200_000)).get().hasLyrics(), "cached");
            check(transport.requests.size() == before, "cache avoids repeat requests");
            LyricsResult missing = service.lookup(new TrackQuery("Unknown Song", "Nobody", "", 100_000)).get();
            check(missing.status() == LyricsResult.Status.NOT_FOUND, "missing " + missing);
            int afterMiss = transport.requests.size();
            service.lookup(new TrackQuery("Unknown Song", "Nobody", "", 100_000)).get();
            check(transport.requests.size() == afterMiss, "negative cache");
        } finally {
            deleteTree(directory);
        }
    }

    private static void serviceRateLimit() throws Exception {
        Path directory = tempDir("ratelimit");
        AtomicLong now = new AtomicLong(0);
        FakeTransport transport = new FakeTransport(uri -> new LrclibClient.Response(429, "", 120));
        try (LyricsService service = new LyricsService(new LrclibClient(transport), new LyricsCache(directory, 8, 8, 60_000, now::get),
                now::get, now::addAndGet)) {
            check(service.lookup(new TrackQuery("A", "B", "", 0)).get().status() == LyricsResult.Status.ERROR, "429 is an error");
            int requests = transport.requests.size();
            check(service.lookup(new TrackQuery("C", "D", "", 0)).get().status() == LyricsResult.Status.ERROR, "backing off");
            check(transport.requests.size() == requests, "no requests during back-off");
            now.addAndGet(121_000);
            service.lookup(new TrackQuery("C", "D", "", 0)).get();
            check(transport.requests.size() > requests, "resumes after Retry-After");
            check(service.lookup(new TrackQuery("A", "B", "", 0)).get().status() == LyricsResult.Status.ERROR, "errors are not cached as missing");
        } finally {
            deleteTree(directory);
        }
    }

    private static void cancelWaitingLookup() throws Exception {
        Path directory = tempDir("cancel-wait");
        AtomicLong now = new AtomicLong();
        // Real-time limits only stop a hang. Two seconds was too short for the worker thread on a busy PC.
        CountDownLatch waiting = new CountDownLatch(1), resume = new CountDownLatch(1);
        FakeTransport transport = new FakeTransport(uri -> new LrclibClient.Response(404, "", 0));
        try (LyricsService service = new LyricsService(new LrclibClient(transport),
                new LyricsCache(directory, 8, 8, 60_000, now::get), now::get, millis -> {
                    waiting.countDown();
                    check(resume.await(60, TimeUnit.SECONDS), "Throttle was not released");
                    now.addAndGet(millis);
                })) {
            TrackQuery query = new TrackQuery("Daybreak", "Artist", "", 200_000);
            var pending = service.lookup(query);
            check(waiting.await(30, TimeUnit.SECONDS), "Expected a throttled follow-up after the first miss");
            service.cancelPending();
            resume.countDown();
            check(pending.get(30, TimeUnit.SECONDS).status() == LyricsResult.Status.CANCELLED, "Cancelled lookup returned a miss");
            check(transport.requests.size() == 1, "A waiting lookup made another request after cancellation");
            check(service.lookup(query).get(30, TimeUnit.SECONDS).status() == LyricsResult.Status.NOT_FOUND
                    && transport.requests.size() > 1, "Cancellation was cached as a miss");
        } finally {
            resume.countDown();
            deleteTree(directory);
        }
    }

    // ---- playback -------------------------------------------------------------------------------

    private static MediaSession session(String id, PlaybackStatus status, String title, String artist, long position, long updatedEpoch, boolean timeline) {
        return new MediaSession(id, id, MediaSourceKind.fromAppId(id), false, status, title, artist, "", timeline ? 200_000 : 0,
                position, updatedEpoch, 1.0, timeline);
    }

    private static void clock() {
        PlaybackClock clock = new PlaybackClock();
        long ms = 1_000_000_000L; // nanos per second / 1000
        clock.update(session("Spotify.exe", PlaybackStatus.PLAYING, "A", "B", 10_000, 99_000, true), true, false, 100_000, 0);
        check(clock.timing() == TimingSource.REPORTED && clock.anchorPositionMs() == 11_000, "extrapolates from LastUpdatedTime");
        check(clock.positionAt(2 * ms) == 13_000, "advances while playing");
        // One second later the report implies 11 920 ms while the clock predicts 12 000: blended, not snapped.
        clock.update(session("Spotify.exe", PlaybackStatus.PLAYING, "A", "B", 10_000, 99_080, true), false, false, 101_000, ms);
        check(clock.anchorPositionMs() > 11_920 && clock.anchorPositionMs() < 12_000, "jitter blended " + clock.anchorPositionMs());
        long seeks = clock.seekGeneration();
        clock.update(session("Spotify.exe", PlaybackStatus.PLAYING, "A", "B", 90_000, 102_000, true), false, false, 102_000, 2 * ms);
        check(clock.anchorPositionMs() == 90_000 && clock.seekGeneration() == seeks + 1, "seek snaps");
        clock.update(session("Spotify.exe", PlaybackStatus.PAUSED, "A", "B", 91_000, 103_000, true), false, false, 109_000, 9 * ms);
        check(!clock.playing() && clock.positionAt(20 * ms) == 91_000, "paused freezes");
        // Stale timeline: "playing" but last updated longer ago than the song is long.
        clock.update(session("Spotify.exe", PlaybackStatus.PLAYING, "A", "B", 5_000, 1, true), true, false, 500_000, 10 * ms);
        check(clock.timing() == TimingSource.NONE, "stale timeline is not trusted");
        // No timeline: local clock only when the start was observed.
        clock.update(session("chrome", PlaybackStatus.PLAYING, "C", "D", 0, 0, false), true, true, 600_000, 10 * ms);
        check(clock.timing() == TimingSource.ESTIMATED && clock.positionAt(13 * ms) == 3000, "estimated from start");
        clock.update(session("chrome", PlaybackStatus.PLAYING, "E", "F", 0, 0, false), true, false, 600_000, 10 * ms);
        check(clock.timing() == TimingSource.NONE, "joined mid-song without timeline");
    }

    private static void selector() {
        SessionSelector selector = new SessionSelector();
        MediaSession codexPaused = session("OpenAI.Codex!App", PlaybackStatus.PAUSED, "Add premium animated skies", "", 0, 0, true);
        MediaSession tiktokPaused = session("Brave.X", PlaybackStatus.PAUSED, "Felle | TikTok", "", 0, 0, true);
        check(selector.select(List.of(codexPaused, tiktokPaused), MusicSourcePreference.AUTOMATIC).session() == null, "paused non-music ignored");
        MediaSession spotify = session("Spotify.exe", PlaybackStatus.PLAYING, "Song", "Artist", 0, 0, true);
        MediaSession chrome = session("Chrome", PlaybackStatus.PLAYING, "Video", "Channel", 0, 0, true);
        check(selector.select(List.of(codexPaused, spotify), MusicSourcePreference.AUTOMATIC).session() == spotify, "playing music chosen");
        check(selector.select(List.of(chrome, spotify), MusicSourcePreference.AUTOMATIC).session() == spotify, "sticky while both play");
        MediaSession spotifyPaused = session("Spotify.exe", PlaybackStatus.PAUSED, "Song", "Artist", 0, 0, true);
        check(selector.select(List.of(chrome, spotifyPaused), MusicSourcePreference.AUTOMATIC).session() == chrome, "playing beats paused");
        check(selector.select(List.of(chrome, spotify), MusicSourcePreference.AUTOMATIC).session() == chrome, "new choice is sticky");
        selector.reset();
        SessionSelector.Selection onlySpotify = selector.select(List.of(chrome), MusicSourcePreference.SPOTIFY);
        check(onlySpotify.session() == null && onlySpotify.status().contains("Google Chrome is playing"), "preference status " + onlySpotify.status());
        check(selector.select(List.of(chrome, spotifyPaused), MusicSourcePreference.SPOTIFY).session() == spotifyPaused, "preferred paused music");
        check(selector.select(List.of(), MusicSourcePreference.AUTOMATIC).status().equals("No media apps detected"), "empty status");
    }

    private static void classification() {
        check(MediaSourceKind.fromAppId("Spotify.exe") == MediaSourceKind.SPOTIFY, "spotify exe");
        check(MediaSourceKind.fromAppId("SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify") == MediaSourceKind.SPOTIFY, "spotify store");
        check(MediaSourceKind.fromAppId("Chrome") == MediaSourceKind.BROWSER && MediaSourceKind.fromAppId("MSEdge") == MediaSourceKind.BROWSER, "browsers");
        check(MediaSourceKind.fromAppId("Brave.GWZOPFQ2H6HAX3QOUAOECUYPNU") == MediaSourceKind.BROWSER, "brave");
        check(MediaSourceKind.fromAppId("308046B0AF4A39CB") == MediaSourceKind.BROWSER, "firefox aumid");
        check(MediaSourceKind.appLabel("Chrome._crx_cinhimbnkkaeohfgghhklpknlkffjgod").equals("YouTube Music app"), "ytm pwa");
        check(MediaSourceKind.fromAppId("AppleInc.AppleMusicWin_nzyj5cx40ttqa!App") == MediaSourceKind.OTHER, "other");
        check(MediaSourceKind.appLabel("foobar2000.exe").equals("foobar2000"), "exe label");
        check(MediaSourceKind.appLabel("OpenAI.Codex_2p2nqsd0c76g0!App").equals("Codex"), "packaged app label");
    }

    private static void config() throws Exception {
        Path directory = tempDir("config");
        Path file = directory.resolve("music.json");
        try {
            MusicVisualizerConfig config = new MusicVisualizerConfig();
            check(config.preferSkyLyrics, "distant sky lyrics enabled by default");
            check(config.worldLyrics && config.lyricsMode == LyricsMode.CINEMATIC && config.lyricsReactive && !config.hudAutoHide,
                    "world lyric defaults");
            config.worldLyrics = false;
            config.lyricsMode = LyricsMode.AMBIENT;
            config.lyricsReactive = false;
            config.hudAutoHide = true;
            config.preferSkyLyrics = false;
            config.enabled = false;
            config.source = MusicSourcePreference.SPOTIFY;
            config.animationStyle = LyricsAnimationStyle.CINEMATIC;
            config.timingOffsetMs = -350;
            config.nextTheme();
            config.save(file);
            MusicVisualizerConfig copy = MusicVisualizerConfig.load(file);
            check(!copy.preferSkyLyrics && !copy.copy().preferSkyLyrics, "sky preference persists and copies");
            MusicVisualizerConfig copied = copy.copy();
            check(!copied.worldLyrics && copied.lyricsMode == LyricsMode.AMBIENT && !copied.lyricsReactive && copied.hudAutoHide,
                    "world lyric settings persist and copy");
            check(!copy.enabled && copy.source == MusicSourcePreference.SPOTIFY && copy.animationStyle == LyricsAnimationStyle.CINEMATIC, "round trip");
            check(copy.timingOffsetMs == -350 && copy.themeLabel().equals("Neon"), "offset + theme " + copy.themeLabel());
            Files.writeString(file, "{\"enabled\":\"yes\",\"source\":\"WINAMP\",\"textScale\":99,\"timingOffsetMs\":99999,\"textColor\":\"#GGGGGG\",\"opacity\":\"NaN\"}");
            copy = MusicVisualizerConfig.load(file);
            check(!copy.enabled && copy.source == MusicSourcePreference.AUTOMATIC && copy.textScale == 2f, "invalid values recover");
            check(copy.timingOffsetMs == 5000 && copy.textColor.equals("#FFFFFF") && copy.opacity == 1f, "bounds");
            Files.writeString(file, "{ broken");
            check(!MusicVisualizerConfig.load(file).enabled, "broken json -> defaults");
            Files.writeString(file, "{\"preferSkyLyrics\":\"false\"}");
            check(MusicVisualizerConfig.load(file).preferSkyLyrics, "malformed sky preference keeps default");
            Files.writeString(file, "{}");
            check(MusicVisualizerConfig.load(file).preferSkyLyrics, "legacy config defaults to distant sky lyrics");
            MusicVisualizerConfig legacy = MusicVisualizerConfig.load(file);
            check(legacy.worldLyrics && legacy.lyricsMode == LyricsMode.CINEMATIC && !legacy.hudAutoHide, "legacy config gains world lyric defaults");
            Files.writeString(file, "{\"lyricsMode\":\"LOUD\",\"worldLyrics\":1,\"hudAutoHide\":true}");
            MusicVisualizerConfig invalid = MusicVisualizerConfig.load(file);
            check(invalid.lyricsMode == LyricsMode.CINEMATIC && invalid.worldLyrics && invalid.hudAutoHide, "invalid mode recovers");
        } finally {
            deleteTree(directory);
        }
    }

    private static void providerFactory() throws Exception {
        var create = Class.forName("dev.felle.visuals.music.media.MediaSessionProviders").getDeclaredMethod("create", String.class);
        create.setAccessible(true);
        MediaSessionProvider linux = (MediaSessionProvider) create.invoke(null, "Linux");
        check(!linux.isSupported() && linux.poll().isEmpty() && linux.status().contains("Windows"), "graceful off Windows");
        MediaSessionProvider mac = (MediaSessionProvider) create.invoke(null, "Mac OS X");
        check(!mac.isSupported(), "mac unsupported");
    }

    /** Drives the manager's poll cycle synchronously with a scripted provider and lyrics backend. */
    private static void manager() throws Exception {
        Path directory = tempDir("manager");
        AtomicLong now = new AtomicLong(10_000_000);
        List<List<MediaSession>> script = new ArrayList<>();
        MediaSessionProvider provider = new MediaSessionProvider() {
            @Override public boolean isSupported() { return true; }
            @Override public String status() { return "fake"; }
            @Override public List<MediaSession> poll() { return script.isEmpty() ? List.of() : script.removeFirst(); }
            @Override public void close() {}
        };
        LrclibRecord hit = record("Song One", "Artist", 200, "[00:01.00]First line\n[00:05.00]Second line");
        FakeTransport transport = new FakeTransport(uri -> uri.getPath().endsWith("/get") && uri.getRawQuery().contains("Song+One")
                ? new LrclibClient.Response(200, json(hit), 0) : new LrclibClient.Response(200, "[]", 0));
        LyricsService lyrics = new LyricsService(new LrclibClient(transport), new LyricsCache(directory, 8, 8, 60_000, now::get), now::get, millis -> {});
        MusicVisualizerManager manager = new MusicVisualizerManager(() -> provider, lyrics, now::get);
        try {
            MediaSession one = new MediaSession("Spotify.exe", "Spotify.exe", MediaSourceKind.SPOTIFY, true, PlaybackStatus.PLAYING,
                    "Song One", "Artist", "Album", 200_000, 30_000, now.get(), 1.0, true);
            script.add(List.of(one));
            check(manager.cycle() == MusicVisualizerManager.PLAYING_POLL_MS, "playing cadence");
            PlaybackSnapshot first = manager.snapshot();
            check(first.hasTrack() && first.track().title().equals("Song One") && first.lyrics().status() == LyricsResult.Status.SEARCHING, "track detected");
            check(transport.requests.isEmpty(), "lyrics debounced");
            now.addAndGet(800);
            script.add(List.of(one));
            manager.cycle();
            // Lookup completes on the lyrics thread and hands back via the (absent) poller; poll the future result instead.
            for (int i = 0; i < 200 && transport.requests.isEmpty(); i++) Thread.sleep(5);
            check(!transport.requests.isEmpty(), "lyrics requested after debounce");
            long generation = manager.snapshot().trackGeneration();
            MediaSession two = new MediaSession("Spotify.exe", "Spotify.exe", MediaSourceKind.SPOTIFY, true, PlaybackStatus.PLAYING,
                    "Song Two", "Artist", "Album", 180_000, 0, now.get(), 1.0, true);
            script.add(List.of(two));
            manager.cycle();
            check(manager.snapshot().trackGeneration() == generation + 1 && manager.snapshot().track().title().equals("Song Two"), "song change");
            check(manager.snapshot().lyrics().status() == LyricsResult.Status.SEARCHING, "lyrics reset on change");
            script.add(List.of());
            check(manager.cycle() == MusicVisualizerManager.IDLE_POLL_MS && !manager.snapshot().hasTrack(), "app closed -> idle");
            check(manager.snapshot().sourceStatus().equals("No media apps detected"), "idle status");
        } finally {
            manager.close();
            deleteTree(directory);
        }
    }

    /** An in-flight request may finish. Its fallback search must not start after disabling. */
    private static void cancelActiveLookup(boolean wholeModule) throws Exception {
        Path directory = tempDir("cancel-active");
        CountDownLatch inFlight = new CountDownLatch(1), finish = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        AtomicLong now = new AtomicLong(100_000);
        var hit = new LrclibRecord(1, "Daybreak", "Artist", "", 200, true, false, "", "", "");
        var service = new LyricsService(new LrclibClient(uri -> {
            if (requests.incrementAndGet() == 1) {
                inFlight.countDown();
                check(finish.await(3, TimeUnit.SECONDS), "In-flight lookup timed out");
                completed.countDown();
                return new LrclibClient.Response(404, "", 0);
            }
            return new LrclibClient.Response(200, json(hit), 0);
        }), new LyricsCache(directory, 8, 8, 60_000, now::get), now::get, now::addAndGet);
        try (var manager = new MusicVisualizerManager(() -> new MediaSessionProvider() {
            @Override public boolean isSupported() { return true; }
            @Override public String status() { return "test"; }
            @Override public List<MediaSession> poll() {
                return List.of(session("test", PlaybackStatus.PLAYING, "Daybreak", "Artist", 0, now.addAndGet(1000), true));
            }
            @Override public void close() {}
        }, service, now::get)) {
            var settings = new MusicVisualizerConfig();
            settings.enabled = true;
            settings.showHud = false;
            manager.applyConfig(settings);
            check(inFlight.await(3, TimeUnit.SECONDS), "First lookup did not start");
            if (wholeModule) settings.enabled = false;
            else settings.showLyrics = false;
            manager.applyConfig(settings);
            finish.countDown();
            // Wait behind the old lookup without issuing another request that would itself supersede it.
            var worker = LyricsService.class.getDeclaredField("worker");
            worker.setAccessible(true);
            ((ExecutorService) worker.get(service)).submit(() -> {}).get(2, TimeUnit.SECONDS);
            check(completed.getCount() == 0, "Disabling interrupted or waited on the in-flight lookup");
            check(requests.get() == 1, "A lookup restarted after disabling");
            check(manager.snapshot().lyrics().status() == LyricsResult.Status.DISABLED, "Late result resurfaced");
            settings.enabled = settings.showLyrics = true;
            manager.applyConfig(settings);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (manager.snapshot().lyrics().status() != LyricsResult.Status.INSTRUMENTAL && System.nanoTime() < deadline)
                Thread.sleep(10);
            check(manager.snapshot().lyrics().status() == LyricsResult.Status.INSTRUMENTAL && requests.get() == 2,
                    "The same track should be eligible once after reactivation");
        } finally {
            finish.countDown();
            deleteTree(directory);
        }
    }

    private static void animation() {
        LyricsAnimator animator = new LyricsAnimator();
        WordPose pose = new WordPose();
        for (LyricsAnimationStyle style : LyricsAnimationStyle.values()) {
            animator.configure(style, 1f, 1f);
            animator.word(pose, -5000, 0, 0.0, 1, false);
            check(pose.alpha < 0.05f, style + " hidden before reveal");
            animator.word(pose, 4000, 0, 0.0, 1, false);
            check(pose.alpha > 0.95f && Math.abs(pose.scale - 1f) < 0.08f, style + " settled " + pose.alpha + " " + pose.scale);
            check(Float.isFinite(pose.x) && Float.isFinite(pose.y) && Float.isFinite(pose.z), style + " finite");
            animator.configure(style, 1f, 0f);
            animator.word(pose, 4000, 0, 0.0, 1, false);
            check(pose.y == 0 && pose.z == 0, style + " zero intensity is static");

            // Calm motion: no spinning, bouncing, zooming or flying toward the camera, at any time or intensity.
            animator.configure(style, 1f, 2f);
            for (int since = -400; since <= 3000; since += 20) for (float sung = 0; sung <= 1; sung += 0.05f) {
                animator.word(pose, since, since / 20 & 7, since / 300.0, sung, true);
                check(pose.rotation == 0, style + " never rotates");
                check(pose.z <= 2.5f, style + " never flies toward the camera: " + pose.z);
                check(pose.scale >= 0.94f && pose.scale <= 1.1f, style + " no zoom: " + pose.scale);
                check(pose.alpha >= 0 && pose.alpha <= 1, style + " alpha range");
            }
            // Word-timed active lines stay readable before each word, and the sung word is brightest.
            animator.configure(style, 1f, 1f);
            animator.word(pose, 4000, 0, 0.0, 0, true);
            float pending = pose.alpha;
            animator.word(pose, 4000, 0, 0.0, 0.5f, true);
            float singing = pose.alpha, emphasis = pose.highlight;
            animator.word(pose, 4000, 0, 0.0, 1, true);
            float done = pose.alpha;
            check(pending >= 0.5f && pending < singing && done > pending && singing > 0.97f, style + " readable word levels " + pending + "/" + singing + "/" + done);
            check(emphasis > 0.8f && pose.highlight < emphasis, style + " sung emphasis relaxes");
            // A dissolving phrase leaves nothing behind.
            for (int index = 0; index < 6; index++) {
                animator.word(pose, 4000, index, 0.0, 1, true);
                animator.exit(pose, 1f, index);
                check(pose.alpha == 0, style + " dissolve completes");
            }
        }
    }

    private static void visibility() {
        check(LyricsVisibility.previous(0) == LyricsVisibility.ACTIVE, "just-finished line is still fully visible");
        float settled = LyricsVisibility.previous(5);
        check(settled >= 0.25f && settled <= 0.35f, "previous line settles to about a third: " + settled);
        for (float t = 0; t < 1; t += 0.05f)
            check(LyricsVisibility.previous(t + 0.05f) <= LyricsVisibility.previous(t), "previous fade is monotonic");
        check(Math.abs(LyricsVisibility.previous(Float.NaN) - LyricsVisibility.PREVIOUS) < 1e-5f, "invalid age settles");

        float floor = 0.11f;
        check(LyricsVisibility.upcoming(6000, floor, 650) == floor, "upcoming line rests almost invisible");
        check(LyricsVisibility.upcoming(6000, 0, 650) == 0, "ambient upcoming line is invisible");
        check(LyricsVisibility.upcoming(651, floor, 650) == floor, "entrance has not begun");
        check(Math.abs(LyricsVisibility.upcoming(0, floor, 650) - LyricsVisibility.UPCOMING_PEAK) < 1e-5f, "entrance peaks when it is sung");
        check(Math.abs(LyricsVisibility.upcoming(-50, floor, 650) - LyricsVisibility.UPCOMING_PEAK) < 1e-5f, "late frames stay at the peak");
        for (long ms = 650; ms > 0; ms -= 25)
            check(LyricsVisibility.upcoming(ms - 25, floor, 650) >= LyricsVisibility.upcoming(ms, floor, 650), "entrance is monotonic");
        check(LyricsVisibility.UPCOMING_PEAK <= LyricsVisibility.PREVIOUS + 1e-6f && floor < 0.15f, "upcoming never outshines previous");

        check(!LyricsVisibility.shouldDissolve(2, true, false), "previous holds while the next line is sung");
        check(LyricsVisibility.shouldDissolve(LyricsVisibility.GAP_HOLD_S, false, false), "musical pause dissolves the previous line");
        check(!LyricsVisibility.shouldDissolve(0.2f, false, false), "brief handovers do not dissolve");
        check(LyricsVisibility.shouldDissolve(1, true, true), "lane needed by the upcoming line");
        check(!LyricsVisibility.shouldDissolve(0.1f, true, true), "settles before giving up the lane");
        check(LyricsVisibility.shouldDissolve(LyricsVisibility.MAX_HOLD_S, true, false), "long holds dissolve");
    }

    private static void energy() {
        LyricLine sparse = LrcParser.parse("[00:01.00]oh\n[00:09.00]x").lines().getFirst();
        Lyrics song = LrcParser.parse("[00:01.00]we walk along the quiet road\n[00:05.00]under a sky of stars tonight\n"
                + "[00:09.00]oh\n[00:15.00]run run run we never stop running now go\n[00:17.00]end of the line");
        float rate = LyricsEnergy.songRate(song);
        check(rate > 0.1f && Float.isFinite(rate), "song rate " + rate);
        float quiet = LyricsEnergy.lineEnergy(song.lines().get(2), rate);
        float loud = LyricsEnergy.lineEnergy(song.lines().get(3), rate);
        check(quiet < 0.4f && loud > 0.6f, "sparse lines read quiet, dense lines powerful: " + quiet + "/" + loud);
        check(LyricsEnergy.lineEnergy(sparse, Float.NaN) >= 0 && LyricsEnergy.lineEnergy(null, rate) == LyricsEnergy.QUIET, "robust energy");
        check(LyricsEnergy.songRate(null) > 0 && LyricsEnergy.songRate(LrcParser.parse("[00:01.00]")) > 0, "empty songs fall back");

        check(LyricsEnergy.scale(0) >= 0.88f && LyricsEnergy.scale(0) < 1 && LyricsEnergy.scale(1) > 1 && LyricsEnergy.scale(1) <= 1.1f,
                "quiet is delicate, powerful slightly larger");
        check(LyricsEnergy.expansion(0.3f, 10) == 1 && LyricsEnergy.expansion(1, 0) == 1, "only held powerful lines expand");
        check(LyricsEnergy.expansion(1, 10) > 1 && LyricsEnergy.expansion(1, 10) <= 1.04f, "expansion is controlled");

        float value = LyricsEnergy.NEUTRAL;
        for (int frame = 0; frame < 6; frame++) value = LyricsEnergy.smooth(value, 1, 1 / 60f);
        check(value < 0.55f, "energy eases instead of pulsing: " + value);
        for (int frame = 0; frame < 600; frame++) value = LyricsEnergy.smooth(value, 1, 1 / 60f);
        check(value > 0.95f, "energy settles on the target");

        check(LyricsEnergy.target(null, rate) == LyricsEnergy.QUIET, "pauses read quiet");
        check(LyricsEnergy.target(song.lines().get(3), rate) == loud, "lyric density");
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static Path tempDir(String name) throws Exception {
        Files.createDirectories(Path.of("build"));
        return Files.createTempDirectory(Path.of("build"), "fellesvisuals-music-" + name + "-");
    }

    private static void deleteTree(Path root) throws Exception {
        if (!Files.exists(root)) return;
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}
