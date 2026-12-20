package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.ArrayList;
import java.util.List;

/** Short, reusable captions. All cuts are expressed in song time, so seeking
 * and pausing need no animation state. Joined syllables are indivisible. */
final class Phrasing {
    record Phrase(int from, int split, int to, long start, long end) {}
    final WordReveal reveal;
    final List<Phrase> phrases = new ArrayList<>();
    final long[] ends;

    Phrasing(LyricLine line) {
        reveal = WordReveal.of(line);
        List<LyricWord> words = line.words();
        ends = new long[words.size()];
        if (words.isEmpty()) return;
        long finish = LyricsTimeline.displayEnd(line);
        for (int i = 0; i < words.size();) {
            int next = i + 1;
            long end = words.get(i).endMs();
            while (next < words.size() && reveal.start(next) == reveal.start(i)) {
                end = Math.max(end, words.get(next++).endMs());
            }
            long limit = next < words.size() ? reveal.start(next) : finish;
            java.util.Arrays.fill(ends, i, next, end > reveal.start(i) ? Math.min(limit, end) : limit);
            i = next;
        }
        int start = 0, count = 0, letters = 0;
        for (int i = 0; i < words.size(); i++) {
            LyricWord word = words.get(i);
            if (!word.joinsPrevious() || i == start) count++;
            String token = word.text();
            letters += token.codePointCount(0, token.length());
            boolean last = i + 1 == words.size();
            if (!last && (words.get(i + 1).joinsPrevious() || reveal.start(i + 1) <= reveal.start(i))) continue;
            long cut = last ? finish : reveal.start(i + 1);
            boolean breath = !last && cut - ends[i] >= 340;
            boolean stop = !token.isEmpty() && ".,!?;…。，！？".indexOf(token.charAt(token.length() - 1)) >= 0;
            boolean room = finish - cut > 320 && cut - reveal.start(start) >= 530;
            boolean full = (count >= 4 || letters >= 18) && words.size() - i > 2;
            if (last || room && (breath || stop && count >= 2 || full)) {
                int split = i;
                while (split > start && words.get(split).joinsPrevious()) split--;
                long at = start == 0 ? line.startMs() : reveal.start(start);
                if (breath) cut = Math.min(cut, ends[i] + 440);
                phrases.add(new Phrase(start, split, i + 1, at, cut));
                start = i + 1;
                count = letters = 0;
            }
        }
    }

    Phrase at(long time) {
        for (int i = 0; i < phrases.size(); i++) {
            Phrase p = phrases.get(i);
            if (time >= p.start && time < p.end) return p;
        }
        return null;
    }

    float emphasis(int word, long time) {
        long start = reveal.start(word), end = ends[word];
        if (time < start || time >= end) return 0;
        float attack = Math.min(75f, (end - start) * .23f);
        float release = Math.min(130f, (end - start) * .34f);
        return LyricsAnimator.smooth((time - start) / attack) * LyricsAnimator.smooth((end - time) / release);
    }
}
