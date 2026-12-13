package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.List;

/**
 * When each word of a line is sung. Lines without word timestamps get estimated timing, spread over the line by word
 * length, so they build up word by word as well. Built once per line.
 */
public final class WordReveal {
    private final long[] start;

    private WordReveal(long[] start) { this.start = start; }

    public static WordReveal of(LyricLine line) {
        List<LyricWord> words = line.words();
        long[] start = new long[words.size()];
        if (line.wordTimed()) for (int i = 0; i < start.length; i++) start[i] = words.get(i).startMs();
        else estimate(line, words, start);
        return new WordReveal(start);
    }

    private static void estimate(LyricLine line, List<LyricWord> words, long[] start) {
        long weight = 0;
        for (LyricWord word : words) weight += word.text().length() + 2;
        // Singing fills most of the line's time and leaves the finished row on screen a moment.
        double msPerUnit = (LyricsTimeline.displayEnd(line) - line.startMs()) * 0.82 / Math.max(1, weight);
        double at = line.startMs();
        for (int i = 0; i < start.length; i++) {
            start[i] = Math.round(at);
            at += (words.get(i).text().length() + 2) * msPerUnit;
        }
    }

    public long start(int word) { return start[word]; }
}
