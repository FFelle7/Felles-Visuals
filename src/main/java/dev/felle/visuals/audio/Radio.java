package dev.felle.visuals.audio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/**
 * The radio: your own music (MP3, WAV, FLAC, OGG, M4A...) or an internet station, played through Minecraft's sound
 * engine. Every sound Minecraft plays goes through the Sound Equalizer, so the bass boost and EQ apply to the radio
 * too. Volume follows the Jukebox/Note Blocks slider times the radio's own volume.
 */
public final class Radio {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    public static final List<String> EXTENSIONS = List.of(".mp3", ".wav", ".flac", ".ogg", ".oga", ".opus", ".m4a", ".aac", ".wma", ".aiff", ".aif");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals");
    private static final Path FILE = DIR.resolve("radio.json");
    private static final Path FOLDER = DIR.resolve("music");
    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d{2}):(\\d{2}(?:\\.\\d+)?)");
    private static final Pattern TAG = Pattern.compile("(?m)^\\s{4}(title|artist)\\s*:\\s*(.+)$");
    private static final Identifier SOUND_EVENT = Identifier.fromNamespaceAndPath("fellesvisuals", "radio");

    /** Saved choices. */
    public static final class Settings {
        public float volume = 0.8f;
        public boolean shuffle = false, repeatOne = false;
        /** Minecraft's own background music waits while the radio plays. */
        public boolean pauseGameMusic = true;
        /** Songs added from elsewhere, by path; the music folder is always included. */
        public List<String> extraFiles = new ArrayList<>();
        /** An internet station (http/https, also .m3u8 streams). */
        public String stationUrl = "";
        public String lastTrack = "";
    }

    public static final Settings SETTINGS = load();
    private static final Random RANDOM = new Random();
    private static List<Path> tracks = List.of();
    private static List<Integer> order = List.of();
    private static int position = -1;
    private static RadioSound playing;
    private static RadioStream stream;
    private static boolean wantPlaying, station;
    private static double offset;
    private static int startedTicks, failures;
    private static String nowPlaying = "", status = "Stopped", trackLength = "";
    private static double lengthSeconds;
    private static long scannedAt;

    private Radio() {}

    // ---- library ----

    public static Path folder() {
        try { Files.createDirectories(FOLDER); }
        catch (IOException error) { LOGGER.log(Level.WARNING, "Could not create the music folder", error); }
        return FOLDER;
    }

    public static boolean supported(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    /** The music folder plus added songs, sorted by name; rescanned at most once a second. */
    public static List<Path> tracks() {
        long now = System.currentTimeMillis();
        if (now - scannedAt < 1000) return tracks;
        scannedAt = now;
        LinkedHashSet<Path> found = new LinkedHashSet<>();
        try (Stream<Path> files = Files.list(folder())) {
            files.filter(Files::isRegularFile).filter(p -> supported(p.getFileName().toString())).forEach(found::add);
        } catch (IOException error) { LOGGER.log(Level.FINE, "Could not list the music folder", error); }
        for (String extra : SETTINGS.extraFiles) {
            try {
                Path path = Path.of(extra);
                if (Files.isRegularFile(path) && supported(path.getFileName().toString())) found.add(path);
            } catch (RuntimeException ignored) { }
        }
        List<Path> sorted = new ArrayList<>(found);
        sorted.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getFileName().toString(), b.getFileName().toString()));
        if (!sorted.equals(tracks)) {
            Path current = current();
            tracks = List.copyOf(sorted);
            reorder();
            if (current != null) {
                int index = tracks.indexOf(current);
                position = index < 0 ? -1 : order.indexOf(index);
            }
        }
        return tracks;
    }

    public static void addFiles() {
        dev.felle.visuals.FileDialogs.open("Music", "mp3;wav;flac;ogg;oga;opus;m4a;aac;wma;aiff;aif", folder(), true, paths -> {
            for (Path path : paths) {
                String text = path.toAbsolutePath().toString();
                if (supported(text) && !SETTINGS.extraFiles.contains(text)) SETTINGS.extraFiles.add(text);
            }
            save();
            scannedAt = 0;
            if (!wantPlaying && !paths.isEmpty()) play(paths.getFirst());
        }, Radio::openFolder);
    }

    public static void openFolder() { com.mojang.blaze3d.Blaze3D.openPath(folder()); }

    public static void clearAdded() {
        SETTINGS.extraFiles.clear();
        save();
        scannedAt = 0;
    }

    private static void reorder() {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) indices.add(i);
        if (SETTINGS.shuffle) Collections.shuffle(indices, RANDOM);
        order = List.copyOf(indices);
    }

    private static Path current() {
        return position >= 0 && position < order.size() && order.get(position) < tracks.size() ? tracks.get(order.get(position)) : null;
    }

    // ---- controls ----

    public static boolean playing() { return wantPlaying; }

    public static String nowPlaying() { return nowPlaying; }

    /** "Playing", "Paused", errors, and the time into the song. */
    public static String status() {
        if (!wantPlaying || stream == null) return status;
        int seconds = (int) Math.max(0, offset + stream.seconds() - 0.5);
        return status + " · " + seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60) + trackLength;
    }

    public static void toggle() {
        if (wantPlaying) pause();
        else resume();
    }

    public static void resume() {
        if (station) { playStation(); return; }
        Path track = current();
        if (track == null) {
            List<Path> all = tracks();
            if (all.isEmpty()) {
                status = SETTINGS.stationUrl.isBlank() ? "Add songs or a station first" : "Press Play station";
                return;
            }
            Path last = all.stream().filter(p -> p.toString().equals(SETTINGS.lastTrack)).findFirst().orElse(null);
            position = last != null ? order.indexOf(all.indexOf(last)) : 0;
            offset = 0;
            track = current();
        }
        start(track, offset, false);
    }

    public static void pause() {
        if (stream != null) offset += Math.max(0, stream.seconds() - 0.5);
        stopSound();
        wantPlaying = false;
        status = "Paused";
    }

    public static void stop() {
        stopSound();
        wantPlaying = false;
        offset = 0;
        status = "Stopped";
    }

    public static void next() { skip(1); }

    public static void previous() {
        // Like most players: back to the start, unless the song only just began.
        if (stream != null && offset + stream.seconds() > 4 && !station) { start(current(), 0, false); return; }
        skip(-1);
    }

    private static void skip(int by) {
        tracks();
        if (order.isEmpty()) return;
        station = false;
        position = Math.floorMod((position < 0 ? 0 : position) + by, order.size());
        start(current(), 0, false);
    }

    public static void play(Path track) {
        tracks();
        scannedAt = 0;
        List<Path> all = tracks();
        int index = all.indexOf(track);
        if (index < 0) return;
        station = false;
        position = order.indexOf(index);
        start(track, 0, false);
    }

    public static void playStation() {
        String url = SETTINGS.stationUrl.strip();
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            status = "Enter a station address starting with http:// or https://";
            return;
        }
        station = true;
        start(null, 0, true);
    }

    public static void setShuffle(boolean on) {
        Path current = current();
        SETTINGS.shuffle = on;
        reorder();
        if (current != null) position = order.indexOf(tracks.indexOf(current));
        save();
    }

    /** Applies live: the playing sound reads it every tick. Saved when the slider is let go (the page saves). */
    public static void setVolume(float volume) {
        SETTINGS.volume = Math.clamp(volume, 0f, 1f);
    }

    private static void start(Path track, double at, boolean live) {
        stopSound();
        if (!live && track == null) return;
        String source = live ? SETTINGS.stationUrl.strip() : track.toAbsolutePath().toString();
        wantPlaying = true;
        offset = at;
        startedTicks = 0;
        nowPlaying = live ? stationName(source) : stem(track);
        trackLength = "";
        lengthSeconds = 0;
        status = "Starting…";
        if (!live) {
            SETTINGS.lastTrack = track.toString();
            save();
        }
        int generation = ++Generation.value;
        CompletableFuture.supplyAsync(() -> {
            try {
                String ffmpeg = dev.felle.visuals.menu.FfmpegInstaller.command();
                if (!live && at < 0.5) describe(ffmpeg, track, generation);
                return new RadioStream(RadioStream.command(ffmpeg, source, at, live), live);
            } catch (IOException error) {
                throw new CompletionException(error);
            }
        }).whenComplete((ready, error) -> Minecraft.getInstance().execute(() -> {
            if (generation != Generation.value || !wantPlaying) {
                if (ready != null) ready.close();
                return;
            }
            if (error != null) {
                Throwable cause = error instanceof CompletionException wrapped && wrapped.getCause() != null ? wrapped.getCause() : error;
                status = "Could not play: " + (cause.getMessage() == null ? "unknown error" : cause.getMessage());
                wantPlaying = false;
                return;
            }
            stream = ready;
            playing = new RadioSound(ready, SETTINGS.volume);
            Minecraft.getInstance().getSoundManager().play(playing);
            status = live ? "Live" : "Playing";
        }));
    }

    /** Reads the song's tags and length off the render thread; only the latest request may set them. */
    private static void describe(String ffmpeg, Path track, int generation) {
        try {
            Process process = new ProcessBuilder(ffmpeg, "-nostdin", "-hide_banner", "-protocol_whitelist", "file",
                    "-i", track.toAbsolutePath().toString()).redirectErrorStream(true).start();
            String text;
            try (var output = process.getInputStream()) {
                text = new String(output.readNBytes(128 * 1024), StandardCharsets.UTF_8);
            } finally {
                process.destroyForcibly();
            }
            String title = "", artist = "";
            Matcher tag = TAG.matcher(text);
            while (tag.find()) {
                if (tag.group(1).equals("title") && title.isEmpty()) title = tag.group(2).strip();
                if (tag.group(1).equals("artist") && artist.isEmpty()) artist = tag.group(2).strip();
            }
            double seconds = 0;
            Matcher duration = DURATION.matcher(text);
            if (duration.find()) seconds = Integer.parseInt(duration.group(1)) * 3600 + Integer.parseInt(duration.group(2)) * 60
                    + Double.parseDouble(duration.group(3));
            String name = title.isEmpty() ? "" : artist.isEmpty() ? title : artist + " – " + title;
            double length = seconds;
            Minecraft.getInstance().execute(() -> {
                if (generation != Generation.value) return;
                if (!name.isEmpty()) nowPlaying = name;
                lengthSeconds = length;
                int whole = (int) length;
                trackLength = length > 0 ? " / " + whole / 60 + ":" + String.format(Locale.ROOT, "%02d", whole % 60) : "";
            });
        } catch (IOException | RuntimeException ignored) {
            // The file name is shown instead.
        }
    }

    private static void stopSound() {
        Generation.value++;
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        if (stream != null) stream.close();
        playing = null;
        stream = null;
    }

    /** Every client tick: next song when one ends, and Minecraft's own music held back while the radio plays. */
    public static void tick(Minecraft client) {
        if (!wantPlaying) return;
        if (SETTINGS.pauseGameMusic) client.getMusicManager().stopPlaying();
        if (playing == null || stream == null) return;
        startedTicks++;
        if (startedTicks < 40 || client.getSoundManager().isActive(playing)) return;
        // The sound ended: the song is over (or the station dropped).
        if (station) {
            status = "Station stopped; reconnecting…";
            start(null, 0, true);
        } else if (stream.drained()) {
            // A file that would not decode at all ends at once; stop after a whole list of those instead of looping.
            failures = stream.seconds() < 0.5 ? failures + 1 : 0;
            if (failures >= Math.max(1, order.size())) {
                stopSound();
                wantPlaying = false;
                failures = 0;
                status = "Could not play these files";
            } else if (SETTINGS.repeatOne && failures == 0) start(current(), 0, false);
            else next();
        } else if (!client.isPaused()) {
            // Stopped early (sound device change, /stopsound): carry on from the same moment.
            start(current(), offset + Math.max(0, stream.seconds() - 1), false);
        }
    }

    private static String stem(Path track) {
        String name = track.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String stationName(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            return host == null ? "Internet radio" : host;
        } catch (IllegalArgumentException invalid) {
            return "Internet radio";
        }
    }

    private static final class Generation { static int value; }

    // ---- the sound ----

    /**
     * A non-positional sound whose audio comes from the radio stream instead of a resource pack. It ticks, so the
     * sound engine picks up volume changes while it plays.
     */
    private static final class RadioSound extends AbstractSoundInstance implements net.minecraft.client.resources.sounds.TickableSoundInstance {
        private final RadioStream audio;

        RadioSound(RadioStream audio, float volume) {
            // A streamed sound event of our own (sounds.json); its placeholder file is never read.
            super(SOUND_EVENT, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.audio = audio;
            this.volume = Math.max(0.0001f, volume);
            this.pitch = 1f;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
            this.looping = false;
        }

        @Override public boolean isStopped() { return playing != this; }

        @Override public void tick() { volume = Math.max(0.0001f, SETTINGS.volume); }

        @Override
        public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean repeatInstantly) {
            return CompletableFuture.completedFuture(audio);
        }
    }

    // ---- settings file ----

    private static Settings load() {
        try {
            if (Files.isRegularFile(FILE)) {
                Settings loaded = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), Settings.class);
                if (loaded != null) {
                    if (loaded.extraFiles == null) loaded.extraFiles = new ArrayList<>();
                    if (loaded.stationUrl == null) loaded.stationUrl = "";
                    if (loaded.lastTrack == null) loaded.lastTrack = "";
                    loaded.volume = Float.isFinite(loaded.volume) ? Math.clamp(loaded.volume, 0f, 1f) : 0.8f;
                    return loaded;
                }
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read radio settings; using defaults", error);
        }
        return new Settings();
    }

    public static void save() {
        try {
            Files.createDirectories(DIR);
            Path temporary = FILE.resolveSibling("radio.json.tmp");
            Files.writeString(temporary, GSON.toJson(SETTINGS), StandardCharsets.UTF_8);
            Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save radio settings", error);
        }
    }

    static double lengthSeconds() { return lengthSeconds; }
}
