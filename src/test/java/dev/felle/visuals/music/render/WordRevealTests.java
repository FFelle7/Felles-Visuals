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

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
