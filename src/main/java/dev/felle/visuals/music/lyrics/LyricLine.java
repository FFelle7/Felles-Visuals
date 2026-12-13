package dev.felle.visuals.music.lyrics;

import java.util.List;

/**
 * @param endMs     end supplied by the provider or the next line's start; -1 when open-ended
 * @param wordTimed true when every word carries a provider timestamp
 */
public record LyricLine(long startMs, long endMs, String text, List<LyricWord> words, boolean wordTimed) {
    public LyricLine {
        text = text == null ? "" : text.strip();
        words = List.copyOf(words);
    }

    /** Empty lines in synced lyrics mark instrumental gaps. */
    public boolean isBreak() { return words.isEmpty(); }
}
