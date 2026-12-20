package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.HudCorner;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.LyricsLayout;
import dev.felle.visuals.music.config.LyricsMode;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/** Every line must build up word by word, with or without timestamps from the lyrics provider. */
public final class WordRevealTests {
    public static void main(String[] args) {
        timedWordsUseTheirTimestamps();
        untimedLinesAreEstimatedInOrder();
        studioTimings();
        soloTimings();
        worldLayouts();
        presetPersistence();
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
        var config = new MusicVisualizerConfig();
        config.showHud=false;
        config.hudAutoHide=true;
        config.timingOffsetMs=-275;
        config.reduceMotion=true;
        config.studio();
        require(config.reduceMotion && config.timingOffsetMs==-275 && config.worldLyrics && config.showHud && !config.hudAutoHide,
                "Studio preserves accessibility and sync");
        require(config.hudCorner==HudCorner.TOP_CENTER && !config.enabled, "Studio shows the top HUD without starting playback");
        var copy=config.copy();
        require(copy.lyricsMode==LyricsMode.STUDIO && copy.lyricsLayout==LyricsLayout.SCATTER
                && copy.lyricsReveal==LyricsReveal.WORD_BY_WORD && copy.fontStyle==LyricsFontStyle.INTER,
                "Studio builds world words in Scatter");
    }

    private static void soloTimings() {
        var lyrics = dev.felle.visuals.music.lyrics.LrcParser.parse("""
                [00:01.00]<00:01.07>In the <00:01.60>moon<00:01.88>light <00:02.30>!<00:02.39> <00:02.75>now
                [00:03.30]one two three
                [00:05.40]
                """);
        var timed = new SoloTiming(lyrics.lines().getFirst());
        require(timed.size()==4 && timed.get(2).text().equals("moonlight!"), "One indexed cue per whole word");
        for (int i=0; i<timed.size(); i++) {
            var cue=timed.get(i);
            require(cue==timed.at(cue.start()) && cue==timed.at(cue.end()-1), "Indexed and time-based lookup agree");
            if (i>0) require(timed.get(i-1).end()<=cue.start(), "Word cues do not overlap");
        }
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
    }

    private static void worldLayouts() {
        var modes = List.of(LyricsLayout.SCATTER, LyricsLayout.ARC, LyricsLayout.SCRIPT);
        float[] equal = {20,20,20,20,20,20};
        for (var mode : modes) {
            var plan = WorldWordPlan.arrange(mode, 0, equal, 16f/9, 1, .16f, false);
            var next = WorldWordPlan.arrange(mode, 1, equal, 16f/9, 1, .16f, false);
            require(!Arrays.equals(plan, next), "Consecutive groups change positions");
            if (mode==LyricsLayout.SCATTER) {
                require(plan[0].x()*plan[1].x()<0 && plan[0].depth()!=plan[1].depth(), "Scatter uses both sides and depth");
                require(Arrays.stream(plan).map(WorldWordPlan.Spot::y).distinct().count()>=3, "Scatter uses separate heights");
            } else {
                require(plan[0].x()<plan[1].x() && plan[1].x()<plan[2].x() && plan[1].y()>plan[4].y(),
                        "Lines read left to right and then down");
                if (mode==LyricsLayout.ARC) require(plan[0].y()>plan[1].y() && plan[2].y()>plan[1].y(), "Arc lifts both edges");
                else require(plan[0].y()<plan[2].y() && plan[1].x()!=plan[4].x(), "Script has rising, staggered lines");
            }
            float[] widths = {7,46,16,22,10,185};
            for (float aspect : new float[]{9f/16,1,16f/9})
                for (float scale : new float[]{.5f,1,2})
                    for (int seed : new int[]{Integer.MIN_VALUE,-1,0,1,2,3,4,5,Integer.MAX_VALUE})
                        for (int n=0; n<=widths.length; n++)
                            checkGroup(mode,seed,Arrays.copyOf(widths,n),aspect,scale);
        }
    }

    private static void checkGroup(LyricsLayout layout, int seed, float[] widths, float aspect, float scale) {
        float vertical = (seed&1)==0 ? -.9f : .9f;
        var plan = WorldWordPlan.arrange(layout,seed,widths,aspect,scale,vertical,false);
        var still = WorldWordPlan.arrange(layout,seed,widths,aspect,scale,vertical,true);
        require(plan.length==widths.length && still.length==plan.length, "Every word has a place");
        require(Arrays.equals(plan,WorldWordPlan.arrange(layout,seed,widths,aspect,scale,vertical,false)),
                "Replaying an identical cue restores the same layout");
        for (int i=0; i<plan.length; i++) {
            var p=plan[i];
            require(still[i].roll()==0, "Reduced motion removes tilt");
            require(p.depth()>0 && Float.isFinite(p.depth()) && p.scale()>0 && Float.isFinite(p.scale()),
                    "Every word has a positive depth and size");
            // Reserve ten units for the glyphs and their shadow at the crop edges.
            double cos=Math.abs(Math.cos(p.roll())), sin=Math.abs(Math.sin(p.roll()));
            double halfX=p.scale()*(.5*widths[i]*cos+5*sin);
            double halfY=p.scale()*(.5*widths[i]*sin+5*cos);
            require(Math.abs(p.x())+halfX<=aspect && Math.abs(p.y())+halfY<=1, "Words fit inside " + aspect + " in " + layout);
            // Use the nine-unit font height for separation between neighbouring words.
            for (int j=0; j<i; j++) {
                var other=plan[j];
                require(Math.abs(p.x()-other.x()) >= .5f*(p.scale()*widths[i]+other.scale()*widths[j])
                                || Math.abs(p.y()-other.y()) >= 4.5f*(p.scale()+other.scale()),
                        "Separate adjacent words in " + layout);
            }
        }
    }

    private static void presetPersistence() {
        try {
            var file=Files.createTempFile("studio-layout-", ".json");
            try {
                for (String preset : List.of("\"lyricsReveal\":\"HIGHLIGHT\"", "\"lyricsLayoutVersion\":2,\"lyricsReveal\":\"SINGLE\"")) {
                    Files.writeString(file, """
                            {"lyricsMode":"STUDIO","fontStyle":"DUET","animationStyle":"KINETIC","hudAutoHide":true,
                             "timingOffsetMs":125,"reduceMotion":true,"textColor":"#F9CA72",%s}
                            """.formatted(preset));
                    var old=MusicVisualizerConfig.load(file);
                    require(old.lyricsLayout==LyricsLayout.SCATTER && old.lyricsReveal==LyricsReveal.WORD_BY_WORD
                            && old.fontStyle==LyricsFontStyle.INTER && !old.hudAutoHide, "Migrate old Studio presets");
                    require(old.timingOffsetMs==125 && old.reduceMotion && old.textRgb()==0xF9CA72, "Keep sync, accessibility and colour");
                }
                Files.writeString(file, """
                        {"lyricsMode":"STUDIO","lyricsLayoutVersion":2,"fontStyle":"DUET",
                         "lyricsReveal":"HIGHLIGHT","hudAutoHide":true,"showHud":false}
                        """);
                var existing=MusicVisualizerConfig.load(file);
                require(existing.lyricsReveal==LyricsReveal.HIGHLIGHT && !existing.showHud && existing.hudAutoHide,
                        "A non-default v2 reveal and a hidden HUD survive the upgrade");
                var config=new MusicVisualizerConfig();
                config.studio();
                config.portraitFraming=true;
                for (var layout : LyricsLayout.values()) {
                    config.layout(layout);
                    require(config.fontStyle==layout.font, "Each preset selects its intended typeface");
                    for (var reveal : List.of(LyricsReveal.SINGLE,LyricsReveal.HIGHLIGHT)) {
                        config.lyricsReveal=reveal;
                        config.hudAutoHide=true;
                        config.save(file);
                        var copy=MusicVisualizerConfig.load(file).copy();
                        require(copy.lyricsLayout==layout && copy.portraitFraming && copy.lyricsReveal==reveal && copy.hudAutoHide,
                                "Explicit layout, framing and reveal survive save, reload and copy");
                    }
                }
            } finally {
                Files.deleteIfExists(file);
            }
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        }
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
