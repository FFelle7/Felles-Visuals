package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.List;

/** Every line must build up word by word, with or without timestamps from the lyrics provider. */
public final class WordRevealTests {
    public static void main(String[] args) {
        timedWordsUseTheirTimestamps();
        untimedLinesAreEstimatedInOrder();
        studioTimings();
        soloTimings();
        System.out.println("WordRevealTests passed");
    }

    private static void timedWordsUseTheirTimestamps() {
        List<LyricWord> words = List.of(new LyricWord("Hate", 100, 500, false), new LyricWord("me", 600, 900, false));
        WordReveal reveal = WordReveal.of(new LyricLine(100, 3000, "Hate me", words, true));
        require(reveal.start(0) == 100 && reveal.start(1) == 600, "Timed words start at their timestamps");
    }

    private static void untimedLinesAreEstimatedInOrder() {
        List<LyricWord> words = List.of(new LyricWord("some", -1, -1, false), new LyricWord("longerword", -1, -1, false), new LyricWord("here", -1, -1, false));
        WordReveal reveal = WordReveal.of(new LyricLine(1000, 7000, "some longerword here", words, false));
        require(reveal.start(0) == 1000, "The first word starts with the line");
        long first = reveal.start(1) - reveal.start(0), second = reveal.start(2) - reveal.start(1);
        require(first > 0 && second > first, "Estimated starts run through the line, longer words taking longer");
    }

    private static void studioTimings() {
        var words = List.of(new LyricWord("In",0,200,false),new LyricWord("the",0,320,false),
                new LyricWord("sun",400,710,false),new LyricWord("light",710,990,true),
                new LyricWord("I",1600,2000,false),new LyricWord("wait",2020,2900,false));
        var p = new Phrasing(new LyricLine(0,3500,"In the sunlight I wait",words,true));
        require(p.at(80).from()==0 && p.at(80).split()==2 && p.at(80).to()==4,"Keep joined syllables on one line");
        require(p.at(1460)==null && p.at(1600).from()==4,"Silence and exact onset");
        require(p.emphasis(0,250)==p.emphasis(1,250) && p.emphasis(0,250)>0,"One shared timestamp");
        require(p.emphasis(2,350)==0 && p.emphasis(2,812)==0,"No early or late emphasis");
        require(p.at(2000)!=null && p.at(100).from()==0 && p.at(3500)==null,"Seek both ways");
        var config = new dev.felle.visuals.music.config.MusicVisualizerConfig();
        config.timingOffsetMs=-275;
        config.reduceMotion=true;
        config.studio();
        require(config.reduceMotion && config.timingOffsetMs==-275 && config.worldLyrics && config.hudAutoHide,
                "Studio preserves accessibility and sync");
        require(config.copy().lyricsMode==dev.felle.visuals.music.config.LyricsMode.STUDIO,"Copy Studio mode");
    }

private static void soloTimings() {
        var lyrics = dev.felle.visuals.music.lyrics.LrcParser.parse("""
                [00:01.00]<00:01.07>In the <00:01.60>moon<00:01.88>light <00:02.30>!<00:02.39> <00:02.75>now
                [00:03.30]one two three
                [00:05.40]
                """);
        var timed = new SoloTiming(lyrics.lines().getFirst());
        require(timed.at(1069)==null && timed.at(1070).text().equals("In"), "First vocal cue");
        require(timed.at(1460).text().equals("the"), "Distribute a shared timestamp");
        require(timed.at(1599).text().equals("the") && timed.at(1600).text().equals("moonlight!"), "Exact replacement");
        require(timed.at(1600)==timed.at(2389), "Syllables and punctuation stay joined");
        require(timed.at(2390)==null && timed.at(2749)==null, "Silence between words");
        require(timed.at(2750).text().equals("now") && timed.at(2750).held(), "Final word");
        require(timed.at(3300)==null && timed.at(1700).text().equals("moonlight!"), "Seek backwards");
        var plain = new SoloTiming(lyrics.lines().get(1));
        var order = new java.util.ArrayList<String>();
        for (long time=3300;time<5400;time++) {
            var cue=plain.at(time);
            require(cue != null && !cue.text().contains(" "), "Exactly one visible word");
            require(plain.at(time)==cue && time>=cue.start() && time<cue.end(), "Pause keeps the same cue");
            if (order.isEmpty() || !order.getLast().equals(cue.text())) order.add(cue.text());
        }
        require(order.equals(List.of("one","two","three")) && plain.at(5400)==null, "Line-only lyric timing");
        require(new SoloTiming(lyrics.lines().getLast()).at(5700)==null, "Empty instrumental");
        var config = new dev.felle.visuals.music.config.MusicVisualizerConfig();
        config.studio();
        require(config.copy().lyricsReveal==dev.felle.visuals.music.config.LyricsReveal.SINGLE,"Studio opens in Single");
        try {
            var dir = java.nio.file.Files.createTempDirectory("solo-config-");
            var file = dir.resolve("music.json");
            java.nio.file.Files.writeString(file, """
                    {"lyricsMode":"STUDIO","fontStyle":"DUET","lyricsReveal":"HIGHLIGHT","hudAutoHide":true,"timingOffsetMs":125}
                    """);
            var old = dev.felle.visuals.music.config.MusicVisualizerConfig.load(file);
            require(old.lyricsReveal==dev.felle.visuals.music.config.LyricsReveal.SINGLE && old.timingOffsetMs==125,
                    "Old Studio preset adopts one word and preserves sync");
            old.lyricsReveal=dev.felle.visuals.music.config.LyricsReveal.HIGHLIGHT;
            old.save(file);
            require(dev.felle.visuals.music.config.MusicVisualizerConfig.load(file).lyricsReveal==old.lyricsReveal,
                    "Keep a deliberate choice of Highlight");
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(dir.resolve("music.json.bak"));
            java.nio.file.Files.deleteIfExists(dir);
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        }
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
