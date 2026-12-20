package dev.felle.visuals.music.config;

/** How the words of a line reach the screen. */
public enum LyricsReveal {
    SINGLE("Single", "One centred word at a time, replaced on the next vocal cue"),
    WORD_BY_WORD("Build", "Each word appears in its place as it is sung, building the row up"),
    HIGHLIGHT("Highlight", "Read ahead with the current word in colour"),
    WHOLE_LINE("Line", "The whole row appears at once");

    public final String label, description;
    LyricsReveal(String label, String description) { this.label = label; this.description = description; }
}
