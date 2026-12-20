package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.ArrayList;
import java.util.List;

/** A single non-overlapping caption at any point in the song. Construct once
 * per line. Seeking, pausing and replaying need no timers or catch-up events. */
final class SoloTiming {
    record Cue(String text, long start, long end, boolean held) {}
    private record Token(String text, long start, long end, int weight) {}
    private final Cue[] cues;

    SoloTiming(LyricLine line) {
        List<LyricWord> words = line.words();
        long finish = LyricsTimeline.displayEnd(line);
        List<Token> tokens = new ArrayList<>(words.size());
        for (int i = 0; i < words.size();) {
            LyricWord first = words.get(i++);
            StringBuilder joined = new StringBuilder(first.text());
            long end = first.endMs();
            while (i < words.size() && (words.get(i).joinsPrevious() || suffix(words.get(i).text()))) {
                LyricWord part = words.get(i++);
                joined.append(part.text());
                end = Math.max(end, part.endMs());
            }
            String text = joined.toString().strip();
            if (text.isEmpty()) continue;
            int length = text.codePointCount(0, text.length());
            int weight = 4 + Math.min(10, length) + (".,!?;…。，！？".indexOf(text.charAt(text.length()-1)) >= 0 ? 3 : 0);
            long start = line.wordTimed() ? Math.max(first.startMs(), line.startMs()) : line.startMs();
            if (!tokens.isEmpty()) start = Math.max(start, tokens.getLast().start());
            tokens.add(new Token(text, start, end, weight));
        }
        cues = new Cue[tokens.size()];
        for (int i = 0; i < tokens.size();) {
            long start = tokens.get(i).start(), end = tokens.get(i).end();
            int j = i + 1, total = tokens.get(i).weight();
            // Plain LRC and multi-word tags both share one time interval.
            // Split that interval only. Never move a distinct provider onset.
            while (j < tokens.size() && tokens.get(j).start() == start) {
                end = Math.max(end, tokens.get(j).end());
                total += tokens.get(j++).weight();
            }
            long limit = j < tokens.size() ? Math.min(finish, tokens.get(j).start()) : finish;
            if (!line.wordTimed() || end <= start) end = limit;
            end = Math.min(end, limit);
            // A missing closing tag can leave the final word spanning an instrumental.
            if (line.wordTimed() && j == tokens.size() && end == line.endMs() && end-start > 5500L * (j-i))
                end = start + 2400L * (j-i);
            int consumed = 0;
            long from = start;
            for (int k = i; k < j; k++) {
                Token t = tokens.get(k);
                consumed += t.weight();
                long to = k+1 == j ? end : start + Math.round((end-start) * (consumed / (double)total));
                boolean held = k+1 == tokens.size() || to-from >= 850 || k+1 == j && limit-end >= 300;
                cues[k] = new Cue(t.text(), from, to, held);
                from = to;
            }
            i = j;
        }
    }

    private static boolean suffix(String value) {
        return !value.isEmpty() && value.codePoints().allMatch(c -> ".,!?;:…。，！？)]}”’".indexOf(c) >= 0);
    }

    int size() { return cues.length; }
    Cue get(int index) { return cues[index]; }

    Cue at(long time) {
        int lo = 0, hi = cues.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cues[mid].start() <= time) lo = mid + 1;
            else hi = mid;
        }
        return lo == 0 || time >= cues[lo-1].end() ? null : cues[lo-1];
    }
}
