package dev.felle.visuals.music.config;

/** How the words of a line reach the screen. */
public enum LyricsReveal {
    WORD_BY_WORD("Word by word", "Each word appears in its place as it is sung, building the row up"),
    WHOLE_LINE("Whole line", "The whole row appears at once");

    public final String label, description;
    LyricsReveal(String label, String description) { this.label = label; this.description = description; }
}
