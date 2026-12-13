package dev.felle.visuals.music.lyrics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Time-ordered synchronized lyrics. Immutable and safe to share with the render thread. */
public record Lyrics(List<LyricLine> lines, boolean wordTimed) {
    public Lyrics { lines = List.copyOf(lines); }

    /** Index of the last line starting at or before {@code timeMs}, or -1. */
    public int lineIndexAt(long timeMs) {
        int low = 0, high = lines.size() - 1, found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (lines.get(mid).startMs() <= timeMs) { found = mid; low = mid + 1; }
            else high = mid - 1;
        }
        return found;
    }

    public boolean isEmpty() { return lines.stream().allMatch(LyricLine::isBreak); }

    /** Splits plain text into untimed display words. */
    static List<LyricWord> untimedWords(String text) {
        List<LyricWord> words = new ArrayList<>();
        for (String token : text.strip().split("\\s+")) if (!token.isEmpty()) words.add(new LyricWord(token, -1, -1, false));
        return words;
    }

    /** Sorts lines and fills open ends from the next line's start; word ends from the next word. */
    static Lyrics finish(List<LyricLine> raw) {
        List<LyricLine> sorted = new ArrayList<>(raw);
        sorted.sort(Comparator.comparingLong(LyricLine::startMs));
        List<LyricLine> result = new ArrayList<>(sorted.size());
        boolean anyWordTimed = false;
        for (int i = 0; i < sorted.size(); i++) {
            LyricLine line = sorted.get(i);
            long nextStart = i + 1 < sorted.size() ? sorted.get(i + 1).startMs() : -1;
            long end = line.endMs() > line.startMs() ? line.endMs() : nextStart;
            List<LyricWord> words = line.words();
            if (line.wordTimed()) {
                List<LyricWord> filled = new ArrayList<>(words.size());
                for (int w = 0; w < words.size(); w++) {
                    LyricWord word = words.get(w);
                    long wordEnd = word.endMs() > word.startMs() ? word.endMs()
                            : w + 1 < words.size() ? words.get(w + 1).startMs() : end;
                    filled.add(new LyricWord(word.text(), word.startMs(), wordEnd, word.joinsPrevious()));
                }
                words = filled;
                anyWordTimed = true;
            }
            result.add(new LyricLine(line.startMs(), end, line.text(), words, line.wordTimed()));
        }
        return new Lyrics(result, anyWordTimed);
    }
}
