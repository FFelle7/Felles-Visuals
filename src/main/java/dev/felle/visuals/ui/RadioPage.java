package dev.felle.visuals.ui;

import dev.felle.visuals.audio.Radio;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.lab.InfoControl;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/** The radio: your own songs or an internet station, through the Sound Equalizer. */
final class RadioPage {
    private static final int ACCENT = 0x7FD8FF;
    /** The library lists this many songs; the rest play in order or on shuffle. */
    private static final int LISTED = 60;

    private RadioPage() {}

    static HubPage create() {
        return new HubPage("radio", "Radio", "Play your own music or an internet station, with the equalizer",
                Glass.ICON_MUSIC, ACCENT,
                new ToggleControl(Radio::playing, on -> { if (on) Radio.resume(); else Radio.pause(); }),
                () -> Radio.playing() ? Radio.nowPlaying() : Radio.status(), RadioPage::sections);
    }

    private static List<Section> sections() {
        var s = Radio.SETTINGS;
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("Now playing",
                new Row("Song", "What is playing. The Sound Equalizer's bass boost and EQ apply to it.",
                        new InfoControl(() -> Radio.nowPlaying().isEmpty() ? "Nothing yet" : Radio.nowPlaying())),
                new Row("Status", "Time into the song and its length.", new InfoControl(Radio::status)),
                new Row("Play / pause", "Also on a key: Controls → FellesVisuals → Radio: play / pause.",
                        new ButtonControl("Play / pause", true, Radio::toggle)),
                new Row("Next song", "Also on a key: Radio: next song.", new ButtonControl("Next", false, Radio::next)),
                new Row("Previous song", "Back to the start of the song, or the one before it.",
                        new ButtonControl("Previous", false, Radio::previous)),
                new Row("Stop", "Stops and forgets the position in the song.", new ButtonControl("Stop", false, Radio::stop)),
                new Row("Volume", "On top of Minecraft's Jukebox/Note Blocks volume.",
                        new SliderControl(0, 1, 0.01, () -> s.volume, v -> { Radio.setVolume((float) v); Radio.save(); },
                                v -> Math.round(v * 100) + "%"))));
        sections.add(new Section("Playback",
                new Row("Shuffle", "Play the library in a random order.",
                        new ToggleControl(() -> s.shuffle, Radio::setShuffle)),
                new Row("Repeat song", "Play the same song again when it ends.",
                        new ToggleControl(() -> s.repeatOne, v -> { s.repeatOne = v; Radio.save(); })),
                new Row("Pause game music", "Minecraft's own background music waits while the radio plays.",
                        new ToggleControl(() -> s.pauseGameMusic, v -> { s.pauseGameMusic = v; Radio.save(); }))));
        sections.add(new Section("Your music",
                new Row("Add songs", "MP3, WAV, FLAC, OGG, OPUS, M4A, AAC, WMA or AIFF. Songs stay where they are.",
                        new ButtonControl("Add songs...", true, Radio::addFiles)),
                new Row("Music folder", "Anything you put in this folder is in the library too.",
                        new ButtonControl("Open folder", false, Radio::openFolder)),
                new Row("Forget added songs", "Removes songs added from other folders from the list; the files are untouched.",
                        new ButtonControl("Forget", false, Radio::clearAdded), () -> !s.extraFiles.isEmpty())));
        sections.add(new Section("Internet radio",
                new Row("Station", "Copy a station's stream address (http or https, .mp3, .aac or .m3u8), then paste it here.",
                        new InfoControl(() -> s.stationUrl.isBlank() ? "None" : shorten(s.stationUrl))),
                new Row("Paste address", "Uses the address on your clipboard.",
                        new ButtonControl("Paste", false, () -> {
                            String text = Minecraft.getInstance().keyboardHandler.getClipboard().strip();
                            if (text.length() < 2048 && (text.startsWith("http://") || text.startsWith("https://"))) {
                                s.stationUrl = text;
                                Radio.save();
                            }
                        })),
                new Row("Play station", "Streams it live; reconnects by itself if the connection drops.",
                        new ButtonControl("Play station", true, Radio::playStation), () -> !s.stationUrl.isBlank())));
        List<Path> tracks = Radio.tracks();
        List<Row> library = new ArrayList<>();
        if (tracks.isEmpty()) library.add(new Row("Empty", "Add songs or put them in the music folder.", new InfoControl(() -> "")));
        for (int i = 0; i < Math.min(LISTED, tracks.size()); i++) {
            Path track = tracks.get(i);
            library.add(new Row(label(track), track.getParent() == null ? "" : track.getParent().toString(),
                    new ButtonControl("Play", false, () -> Radio.play(track))));
        }
        if (tracks.size() > LISTED) library.add(new Row("+" + (tracks.size() - LISTED) + " more",
                "Every song in the library plays in order or on shuffle.", new InfoControl(() -> "")));
        sections.add(new Section("Library · " + tracks.size() + (tracks.size() == 1 ? " song" : " songs"), library));
        return sections;
    }

    private static String label(Path track) {
        String name = track.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String shorten(String url) {
        String text = url.replaceFirst("^https?://", "");
        return text.length() > 42 ? text.substring(0, 41) + "…" : text;
    }
}
