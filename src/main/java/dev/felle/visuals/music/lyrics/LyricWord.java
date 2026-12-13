package dev.felle.visuals.music.lyrics;

/**
 * One displayable word or syllable.
 *
 * @param startMs       provider timestamp, or -1 when the line is only line-timed
 * @param endMs         provider end (or next word start), or -1 when unknown
 * @param joinsPrevious true for syllables that render without a space before them
 */
public record LyricWord(String text, long startMs, long endMs, boolean joinsPrevious) {
    public boolean timed() { return startMs >= 0; }
}
