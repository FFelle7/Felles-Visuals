package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.List;

/** Every line must build up word by word, with or without timestamps from the lyrics provider. */
public final class WordRevealTests {
    public static void main(String[] args) {
        timedWordsUseTheirTimestamps();
        untimedLinesAreEstimatedInOrder();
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

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
