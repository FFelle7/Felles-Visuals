package dev.felle.visuals.music.lyrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses LRC: {@code [mm:ss.xx]} line tags (several per line allowed), {@code [offset:±ms]}, and the
 * enhanced {@code <mm:ss.xx>} word tags. Timestamps are only ever taken from the input.
 */
public final class LrcParser {
    private static final Pattern LINE_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>");
    private static final Pattern META_TAG = Pattern.compile("^\\[([a-zA-Z#]+):(.*)]$");

    private LrcParser() {}

    public static Lyrics parse(String lrc) {
        if (lrc == null || lrc.isBlank()) return new Lyrics(List.of(), false);
        long offset = 0;
        List<LyricLine> lines = new ArrayList<>();
        for (String rawLine : lrc.split("\\r?\\n")) {
            String line = rawLine.strip();
            if (line.isEmpty()) continue;
            Matcher tag = LINE_TAG.matcher(line);
            if (!tag.lookingAt()) {
                Matcher meta = META_TAG.matcher(line);
                if (meta.matches() && meta.group(1).toLowerCase(Locale.ROOT).equals("offset")) {
                    try { offset = Long.parseLong(meta.group(2).strip().replace("+", "")); }
                    catch (NumberFormatException ignored) { /* malformed offset tag: ignore */ }
                }
                continue;
            }
            List<Long> times = new ArrayList<>();
            int textStart = 0;
            tag.reset();
            while (tag.find() && tag.start() == textStart) {
                times.add(toMillis(tag.group(1), tag.group(2), tag.group(3)));
                textStart = tag.end();
            }
            String body = line.substring(textStart);
            for (long time : times) lines.add(parseBody(time, body));
        }
        // LRC "offset": positive values make lyrics appear earlier.
        if (offset != 0) {
            List<LyricLine> shifted = new ArrayList<>(lines.size());
            for (LyricLine line : lines) shifted.add(shift(line, -offset));
            lines = shifted;
        }
        return Lyrics.finish(lines);
    }

    private static LyricLine parseBody(long lineStart, String body) {
        Matcher matcher = WORD_TAG.matcher(body);
        List<long[]> tags = new ArrayList<>(); // {timeMs, matchStart, matchEnd}
        while (matcher.find())
            tags.add(new long[] {toMillis(matcher.group(1), matcher.group(2), matcher.group(3)), matcher.start(), matcher.end()});
        if (tags.isEmpty()) {
            String text = body.strip();
            return new LyricLine(lineStart, -1, text, Lyrics.untimedWords(text), false);
        }
        List<LyricWord> words = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        String leading = body.substring(0, (int) tags.getFirst()[1]);
        if (!leading.isBlank()) { words.addAll(timedTokens(leading, lineStart, false)); plain.append(leading); }
        boolean previousEndedWithSpace = leading.isEmpty() || Character.isWhitespace(leading.charAt(leading.length() - 1));
        for (int i = 0; i < tags.size(); i++) {
            long time = tags.get(i)[0];
            int from = (int) tags.get(i)[2];
            int to = i + 1 < tags.size() ? (int) tags.get(i + 1)[1] : body.length();
            String segment = body.substring(from, to);
            if (segment.isBlank()) {
                // A tag followed by nothing (or only spaces) marks the previous word's end.
                if (!words.isEmpty() && words.getLast().endMs() < 0) {
                    LyricWord last = words.removeLast();
                    words.add(new LyricWord(last.text(), last.startMs(), time, last.joinsPrevious()));
                }
                if (!segment.isEmpty()) previousEndedWithSpace = true;
                continue;
            }
            boolean joins = !words.isEmpty() && !previousEndedWithSpace && !Character.isWhitespace(segment.charAt(0));
            words.addAll(timedTokens(segment, time, joins));
            plain.append(segment);
            previousEndedWithSpace = Character.isWhitespace(segment.charAt(segment.length() - 1));
        }
        return new LyricLine(lineStart, -1, plain.toString().replaceAll("\\s+", " "), words, !words.isEmpty());
    }

    /** A timed segment may hold several space separated words that share its timestamp. */
    private static List<LyricWord> timedTokens(String segment, long time, boolean firstJoins) {
        List<LyricWord> result = new ArrayList<>();
        for (String token : segment.strip().split("\\s+"))
            if (!token.isEmpty()) result.add(new LyricWord(token, time, -1, result.isEmpty() && firstJoins));
        return result;
    }

    private static LyricLine shift(LyricLine line, long delta) {
        List<LyricWord> words = new ArrayList<>(line.words().size());
        for (LyricWord word : line.words())
            words.add(new LyricWord(word.text(), word.timed() ? Math.max(0, word.startMs() + delta) : -1,
                    word.endMs() >= 0 ? Math.max(0, word.endMs() + delta) : -1, word.joinsPrevious()));
        return new LyricLine(Math.max(0, line.startMs() + delta), line.endMs() >= 0 ? Math.max(0, line.endMs() + delta) : -1,
                line.text(), words, line.wordTimed());
    }

    static long toMillis(String minutes, String seconds, String fraction) {
        long ms = Long.parseLong(minutes) * 60_000L + Long.parseLong(seconds) * 1000L;
        if (fraction != null) {
            int value = Integer.parseInt(fraction);
            ms += switch (fraction.length()) { case 1 -> value * 100L; case 2 -> value * 10L; default -> value; };
        }
        return ms;
    }
}
