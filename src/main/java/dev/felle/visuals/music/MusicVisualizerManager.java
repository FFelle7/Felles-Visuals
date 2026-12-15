package dev.felle.visuals.music;

import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.lyrics.LyricsService;
import dev.felle.visuals.music.lyrics.TrackQuery;
import dev.felle.visuals.music.media.MediaProviderException;
import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSessionProvider;
import dev.felle.visuals.music.media.PlaybackStatus;
import dev.felle.visuals.music.playback.MusicTrack;
import dev.felle.visuals.music.playback.PlaybackClock;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.playback.SessionSelector;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detection pipeline: polls the OS media sessions on its own daemon thread, follows one session,
 * smooths its clock, fetches lyrics asynchronously and publishes an immutable {@link PlaybackSnapshot}.
 * The render thread only ever reads {@link #snapshot()} and {@link #artwork()}.
 */
public final class MusicVisualizerManager implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    static final long PLAYING_POLL_MS = 250, IDLE_POLL_MS = 1000, MAX_ERROR_BACKOFF_MS = 30_000;
    static final long LYRICS_DEBOUNCE_MS = 700, ARTWORK_DELAY_MS = 1000, LYRICS_RETRY_MS = 30_000;
    static final int MAX_LYRICS_RETRIES = 3;
    private static final LyricsResult LYRICS_OFF = LyricsResult.of(LyricsResult.Status.DISABLED, "Lyrics are turned off");

    /** Encoded album art for one track; {@code bytes} is null when the player has none. */
    public record Artwork(String trackIdentity, byte[] bytes) {}

    private final Supplier<MediaSessionProvider> providerFactory;
    private final LyricsService lyricsService;
    private final LongSupplier epochClock;
    private volatile MusicVisualizerConfig config = new MusicVisualizerConfig();
    private volatile PlaybackSnapshot snapshot = PlaybackSnapshot.EMPTY;
    private volatile Artwork artwork;
    private final ScheduledExecutorService poller;
    private volatile boolean polling, closed;
    private volatile long pollGeneration;
    // The lyrics switch can be turned off and on without restarting the media provider.
    private long lyricsGeneration, observedLyricsGeneration;

    // Poll-thread confined state.
    private MediaSessionProvider provider;
    private final SessionSelector selector = new SessionSelector();
    private final PlaybackClock clock = new PlaybackClock();
    private final Map<String, String> lastIdentityBySession = new HashMap<>();
    private boolean firstCycle = true;
    private String currentIdentity;
    private MusicTrack currentTrack;
    private long trackGeneration, trackChangedAtMs;
    private String lyricsRequestedFor, artworkRequestedFor;
    private LyricsResult lyricsResult = LyricsResult.of(LyricsResult.Status.DISABLED, "");
    private long lyricsRetryAtMs;
    private int lyricsRetries;
    private long errorBackoffMs;

    public MusicVisualizerManager(Supplier<MediaSessionProvider> providerFactory, LyricsService lyricsService, LongSupplier epochClock) {
        this.providerFactory = providerFactory;
        this.lyricsService = lyricsService;
        this.epochClock = epochClock;
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "FellesVisuals-Music");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY + 1);
            return thread;
        });
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        this.poller = executor;
    }

    public PlaybackSnapshot snapshot() { return snapshot; }
    public Artwork artwork() { return artwork; }
    public MusicVisualizerConfig config() { return config; }

    /** Called on the client thread whenever settings change; starts or stops polling as needed. */
    public synchronized void applyConfig(MusicVisualizerConfig settings) {
        if (closed) return;
        boolean sourceChanged = settings.source != config.source;
        boolean lyricsDisabled = config.showLyrics && !settings.showLyrics;
        config = settings.copy();
        if (config.enabled && !polling) start();
        else if (!config.enabled && polling) stop();
        else if (polling) {
            if (sourceChanged) execute(selector::reset);
            if (lyricsDisabled) {
                ++lyricsGeneration;
                lyricsService.cancelPending();
                if (snapshot.hasTrack()) snapshot = snapshot.withLyrics(LYRICS_OFF);
            }
        }
    }

    private void start() {
        polling = true;
        long generation = ++pollGeneration;
        snapshot = PlaybackSnapshot.idle("Looking for music…", "");
        poller.execute(() -> cycleAndReschedule(generation));
    }

    private void stop() {
        polling = false;
        ++pollGeneration;
        lyricsService.cancelPending();
        // The same thread releases and recreates COM objects, even through rapid off/on toggles.
        poller.execute(this::resetPollState);
        snapshot = PlaybackSnapshot.EMPTY;
        artwork = null;
    }

    private void execute(Runnable task) {
        long generation = pollGeneration;
        if (!polling || closed) return;
        try { poller.execute(() -> {
            if (isCurrent(generation)) task.run();
        }); }
        catch (RejectedExecutionException ignored) { /* stopping */ }
    }

    private boolean isCurrent(long generation) {
        return polling && !closed && generation == pollGeneration;
    }

    private void cycleAndReschedule(long generation) {
        if (!isCurrent(generation)) return;
        long delay;
        try {
            delay = cycle(generation);
        } catch (RuntimeException | LinkageError unexpected) {
            LOGGER.log(Level.WARNING, "FellesVisuals music detection error", unexpected);
            delay = nextErrorBackoff();
        }
        if (!isCurrent(generation) || delay < 0) return;
        try { poller.schedule(() -> cycleAndReschedule(generation), delay, TimeUnit.MILLISECONDS); }
        catch (RejectedExecutionException ignored) { /* stopped meanwhile */ }
    }

    /** A slow provider must never publish a previous session after a disable or restart. */
    private synchronized void publish(long generation, PlaybackSnapshot next) {
        if (closed || generation != pollGeneration) return;
        boolean hideLyrics = !config.showLyrics || observedLyricsGeneration != lyricsGeneration;
        snapshot = next.hasTrack() && hideLyrics ? next.withLyrics(LYRICS_OFF) : next;
    }

    long cycle() { return cycle(pollGeneration); }

    /** One detection pass on the poll thread. Returns the delay until the next pass, or -1 to stop polling. */
    private long cycle(long generation) {
        if (provider == null) provider = providerFactory.get();
        if (!provider.isSupported()) {
            publish(generation, PlaybackSnapshot.idle(provider.status(), ""));
            return -1;
        }
        List<MediaSession> sessions;
        try {
            sessions = provider.poll();
            errorBackoffMs = 0;
        } catch (MediaProviderException error) {
            LOGGER.log(Level.FINE, "Media session poll failed", error);
            publish(generation, PlaybackSnapshot.idle(provider.status(), ""));
            return nextErrorBackoff();
        }
        if (generation != pollGeneration || closed) return -1;
        MusicVisualizerConfig settings = config;
        long now = epochClock.getAsLong();
        long nanos = System.nanoTime();
        SessionSelector.Selection selection = selector.select(sessions, settings.source);
        String detected = describe(sessions);
        MediaSession session = selection.session();

        if (session == null) {
            if (currentIdentity != null) clearTrack();
            rememberSessions(sessions);
            firstCycle = false;
            publish(generation, PlaybackSnapshot.idle(selection.status(), detected));
            return IDLE_POLL_MS;
        }

        MusicTrack track = MusicTrack.of(session);
        boolean changed = !track.identity().equals(currentIdentity);
        boolean observedStart = false;
        if (changed) {
            String previous = lastIdentityBySession.get(session.id());
            // A local clock may only start at 0 when the song demonstrably just began in this session.
            observedStart = !firstCycle && session.status().isPlaying() && (previous == null || !previous.equals(track.identity()));
            currentIdentity = track.identity();
            trackGeneration++;
            trackChangedAtMs = now;
            resetLyrics();
            artworkRequestedFor = null;
            artwork = null;
        }
        currentTrack = track;
        clock.update(session, changed, observedStart, now, nanos);
        rememberSessions(sessions);
        firstCycle = false;

        maybeRequestLyrics(track, now, generation);
        maybeReadArtwork(settings, session, now, generation);
        publish(generation, new PlaybackSnapshot(currentTrack, clock.playing() ? PlaybackStatus.PLAYING : PlaybackStatus.PAUSED,
                clock.anchorPositionMs(), clock.anchorNanos(), clock.rate(), clock.timing(), trackGeneration,
                clock.seekGeneration(), lyricsResult, selection.status(), detected));
        return session.status().isPlaying() ? PLAYING_POLL_MS : IDLE_POLL_MS;
    }

    private void resetLyrics() {
        lyricsRequestedFor = null;
        lyricsRetries = 0;
        lyricsRetryAtMs = 0;
        lyricsResult = LyricsResult.of(LyricsResult.Status.SEARCHING, "Searching for lyrics…");
    }

    // Serialize submission with cancellation. The lookup itself runs on the lyrics worker.
    private synchronized void maybeRequestLyrics(MusicTrack track, long now, long generation) {
        if (closed || generation != pollGeneration || !config.showLyrics) return;
        long requestGeneration = lyricsGeneration;
        if (observedLyricsGeneration != requestGeneration) {
            observedLyricsGeneration = requestGeneration;
            resetLyrics();
        }
        if (track.identity().equals(lyricsRequestedFor)) return;
        if (now - trackChangedAtMs < LYRICS_DEBOUNCE_MS || now < lyricsRetryAtMs) return;
        String identity = track.identity();
        lyricsRequestedFor = identity;
        lyricsResult = LyricsResult.of(LyricsResult.Status.SEARCHING, "Searching for lyrics…");
        lyricsService.lookup(new TrackQuery(track.title(), track.artist(), track.album(), track.durationMs()))
                .whenComplete((result, error) -> execute(() -> acceptLyrics(generation, requestGeneration, identity,
                        error != null ? LyricsResult.of(LyricsResult.Status.ERROR, "Lyrics lookup failed") : result)));
    }

    private synchronized void acceptLyrics(long generation, long requestGeneration, String identity, LyricsResult result) {
        if (!isCurrent(generation) || requestGeneration != lyricsGeneration || !config.showLyrics
                || !identity.equals(currentIdentity) || result.status() == LyricsResult.Status.CANCELLED) return;
        lyricsResult = result;
        if (result.status() == LyricsResult.Status.ERROR && lyricsRetries < MAX_LYRICS_RETRIES) {
            lyricsRetries++;
            lyricsRetryAtMs = epochClock.getAsLong() + LYRICS_RETRY_MS;
            lyricsRequestedFor = null;
        }
        PlaybackSnapshot current = snapshot;
        if (current.track() != null && current.track().identity().equals(identity)) snapshot = current.withLyrics(result);
    }

    private void maybeReadArtwork(MusicVisualizerConfig settings, MediaSession session, long now, long generation) {
        if (generation != pollGeneration || !settings.showHud || !settings.showAlbumArt || currentIdentity.equals(artworkRequestedFor)) return;
        if (now - trackChangedAtMs < ARTWORK_DELAY_MS) return;
        artworkRequestedFor = currentIdentity;
        Artwork next = new Artwork(currentIdentity, provider.readArtwork(session.id()).orElse(null));
        synchronized (this) {
            if (!closed && generation == pollGeneration) artwork = next;
        }
    }

    private void clearTrack() {
        currentIdentity = null;
        currentTrack = null;
        trackGeneration++;
        clock.reset();
        artwork = null;
        lyricsResult = LyricsResult.of(LyricsResult.Status.DISABLED, "");
    }

    private void rememberSessions(List<MediaSession> sessions) {
        lastIdentityBySession.clear();
        for (MediaSession session : sessions) lastIdentityBySession.put(session.id(), MusicTrack.of(session).identity());
    }

    private static String describe(List<MediaSession> sessions) {
        Set<String> parts = new LinkedHashSet<>();
        for (MediaSession session : sessions)
            if (session.hasTrack()) parts.add(session.appLabel() + (session.status().isPlaying() ? " (playing)" : " (paused)"));
        return String.join(", ", parts);
    }

    private long nextErrorBackoff() {
        errorBackoffMs = errorBackoffMs == 0 ? 2000 : Math.min(errorBackoffMs * 2, MAX_ERROR_BACKOFF_MS);
        return errorBackoffMs;
    }

    private void resetPollState() {
        if (provider != null) {
            try { provider.close(); }
            catch (RuntimeException error) { LOGGER.log(Level.FINE, "Closing media provider failed", error); }
            provider = null;
        }
        selector.reset();
        clock.reset();
        lastIdentityBySession.clear();
        firstCycle = true;
        currentIdentity = null;
        currentTrack = null;
        lyricsRequestedFor = null;
        artworkRequestedFor = null;
        lyricsResult = LyricsResult.of(LyricsResult.Status.DISABLED, "");
        errorBackoffMs = 0;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        polling = false;
        ++pollGeneration;
        poller.execute(this::resetPollState);
        poller.shutdown();
        snapshot = PlaybackSnapshot.EMPTY;
        artwork = null;
        lyricsService.close();
    }
}
