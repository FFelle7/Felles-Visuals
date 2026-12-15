package dev.felle.visuals.music.lyrics;

import dev.felle.visuals.music.lyrics.LyricsResult.Status;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Asynchronous, rate-limited lyrics lookups on one daemon worker: LRCLIB first, then NetEase Cloud Music for
 * songs LRCLIB has no synced lyrics for. Only the newest request is worked on:
 * when the user skips tracks, superseded lookups stop before their next HTTP call.
 */
public final class LyricsService implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    static final long MIN_REQUEST_INTERVAL_MS = 1000;
    static final long NETWORK_BACKOFF_MS = 20_000;
    private static final int MAX_EXACT_ATTEMPTS = 3;
    /** NetEase candidates whose lyrics are fetched before giving up (each is one request). */
    private static final int MAX_NETEASE_LYRICS = 2;

    /** Sleeping is injectable so tests can run the rate limiter without waiting. */
    public interface Sleeper { void sleep(long millis) throws InterruptedException; }

    private final LrclibClient client;
    private final NeteaseClient netease;
    private final LyricsCache cache;
    private final LongSupplier clock;
    private final Sleeper sleeper;
    private final ExecutorService worker;
    private final AtomicLong latestTicket = new AtomicLong();
    private long nextRequestAtMs;
    private volatile long backoffUntilMs;

    public LyricsService(LrclibClient client, LyricsCache cache, LongSupplier clock, Sleeper sleeper) {
        this(client, null, cache, clock, sleeper);
    }

    /** @param netease fallback source, or null for LRCLIB only */
    public LyricsService(LrclibClient client, NeteaseClient netease, LyricsCache cache, LongSupplier clock, Sleeper sleeper) {
        this.client = client;
        this.netease = netease;
        this.cache = cache;
        this.clock = clock;
        this.sleeper = sleeper;
        this.worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "FellesVisuals-Lyrics");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
    }

    public CompletableFuture<LyricsResult> lookup(TrackQuery query) {
        long ticket = latestTicket.incrementAndGet();
        try {
            return CompletableFuture.supplyAsync(() -> resolve(query, ticket), worker);
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            return CompletableFuture.completedFuture(LyricsResult.of(Status.CANCELLED, "Lyrics service stopped"));
        }
    }

    /** Let an in-flight call finish under its normal timeout, but skip queued work and further calls. */
    public void cancelPending() { latestTicket.incrementAndGet(); }

    private boolean superseded(long ticket) { return latestTicket.get() != ticket; }

    private static LyricsResult cancelled() { return LyricsResult.of(Status.CANCELLED, "Superseded"); }

    LyricsResult resolve(TrackQuery query, long ticket) {
        if (superseded(ticket)) return cancelled();
        if (query.title().isEmpty()) return LyricsResult.of(Status.NOT_FOUND, "The player did not report a song title");
        String key = query.cacheKey();
        Optional<LyricsCache.Entry> cached = cache.get(key, query.durationMs());
        if (cached.isPresent()) {
            LrclibRecord record = cached.get().record();
            return record == null ? LyricsResult.of(Status.NOT_FOUND, "No synced lyrics found") : LyricsResult.fromRecord(record);
        }
        if (clock.getAsLong() < backoffUntilMs) return neteaseOnly(query, ticket, key, "Lyrics service busy; retrying shortly");
        try {
            Optional<LrclibRecord> found = findRecord(query, ticket);
            if (superseded(ticket)) return cancelled();
            if (found.isPresent()) cache.putFound(key, query.durationMs(), found.get());
            else cache.putMissing(key, query.durationMs());
            return found.map(LyricsResult::fromRecord).orElse(LyricsResult.of(Status.NOT_FOUND, "No synced lyrics found"));
        } catch (LrclibClient.RateLimitedException limited) {
            backoffUntilMs = clock.getAsLong() + limited.retryAfterMs;
            return neteaseOnly(query, ticket, key, "LRCLIB rate limit; retrying later");
        } catch (IOException | RuntimeException error) {
            if (superseded(ticket)) return cancelled();
            backoffUntilMs = clock.getAsLong() + NETWORK_BACKOFF_MS;
            LOGGER.log(Level.INFO, "FellesVisuals lyrics lookup failed: " + error.getMessage());
            return neteaseOnly(query, ticket, key, "Couldn't reach LRCLIB");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return LyricsResult.of(Status.CANCELLED, "Interrupted");
        }
    }

    /**
     * Exact-match lookups over cleaned metadata variants, then one search that can also surface
     * word-synced alternatives. Returns empty only when nothing usable matched.
     */
    private Optional<LrclibRecord> findRecord(TrackQuery query, long ticket) throws IOException, InterruptedException {
        List<TrackQuery> variants = query.variants();
        LrclibRecord exact = null, plainOnly = null;
        for (int i = 0; i < variants.size() && i < MAX_EXACT_ATTEMPTS && exact == null; i++) {
            TrackQuery variant = variants.get(i);
            if (!throttle(ticket)) return Optional.empty();
            Optional<LrclibRecord> record = client.get(variant);
            if (record.isEmpty() || LyricsMatcher.score(variant, record.get()) < 0) continue;
            if (record.get().hasSyncedLyrics() || record.get().instrumental()) exact = record.get();
            else if (plainOnly == null && record.get().hasPlainLyrics()) plainOnly = record.get();
        }
        if (exact != null && (exact.hasWordSync() || exact.instrumental())) return Optional.of(exact);
        if (superseded(ticket)) return Optional.ofNullable(exact);

        TrackQuery searchQuery = variants.isEmpty() ? query : variants.getFirst();
        String searchTitle = TrackQuery.cleanTitle(searchQuery.title());
        String searchArtist = searchQuery.artist().isEmpty() ? "" : TrackQuery.primaryArtist(TrackQuery.cleanArtist(searchQuery.artist()));
        if (!throttle(ticket)) return Optional.empty();
        List<LrclibRecord> results = client.search(searchTitle, searchArtist);
        List<LrclibRecord> wordSynced = new ArrayList<>(), synced = new ArrayList<>();
        for (LrclibRecord record : results) {
            if (record.hasWordSync() && !record.lyricsfile().isBlank()) wordSynced.add(record);
            if (record.hasSyncedLyrics() || record.instrumental()) synced.add(record);
        }
        TrackQuery matchQuery = new TrackQuery(searchQuery.title(), searchQuery.artist(), "", query.durationMs());
        Optional<LrclibRecord> best = LyricsMatcher.best(matchQuery, wordSynced);
        if (best.isPresent()) return best;
        if (exact != null) return Optional.of(exact);
        best = LyricsMatcher.best(matchQuery, synced);
        if (best.isPresent()) return best;
        Optional<LrclibRecord> fallback = neteaseRecord(matchQuery, ticket);
        if (fallback.isPresent()) return fallback;
        return Optional.ofNullable(plainOnly);
    }

    /**
     * LRCLIB is down or backing off: NetEase alone. A hit is cached; a miss is not, so LRCLIB gets its turn
     * once it is back.
     */
    private LyricsResult neteaseOnly(TrackQuery query, long ticket, String key, String unavailable) {
        if (superseded(ticket)) return cancelled();
        try {
            List<TrackQuery> variants = query.variants();
            TrackQuery first = variants.isEmpty() ? query : variants.getFirst();
            Optional<LrclibRecord> found = neteaseRecord(new TrackQuery(first.title(), first.artist(), "", query.durationMs()), ticket);
            if (superseded(ticket)) return cancelled();
            if (found.isPresent()) {
                cache.putFound(key, query.durationMs(), found.get());
                return LyricsResult.fromRecord(found.get());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return LyricsResult.of(Status.CANCELLED, "Interrupted");
        }
        return LyricsResult.of(Status.ERROR, unavailable);
    }

    /**
     * NetEase fallback: search, keep candidates that pass the same title/artist/duration checks, fetch lyrics
     * for the best one or two. Its failures never back off LRCLIB; the song is simply not found there.
     */
    private Optional<LrclibRecord> neteaseRecord(TrackQuery query, long ticket) throws InterruptedException {
        if (netease == null || superseded(ticket)) return Optional.empty();
        try {
            String title = TrackQuery.cleanTitle(query.title());
            String artist = query.artist().isEmpty() ? "" : TrackQuery.primaryArtist(TrackQuery.cleanArtist(query.artist()));
            if (!throttle(ticket)) return Optional.empty();
            List<LrclibRecord> candidates = new ArrayList<>(netease.search(title, artist));
            candidates.removeIf(candidate -> LyricsMatcher.score(query, candidate) < 0);
            candidates.sort(java.util.Comparator.comparingDouble((LrclibRecord candidate) -> LyricsMatcher.score(query, candidate)).reversed());
            for (int i = 0; i < candidates.size() && i < MAX_NETEASE_LYRICS; i++) {
                if (!throttle(ticket)) return Optional.empty();
                Optional<LrclibRecord> found = netease.lyrics(candidates.get(i));
                if (found.isPresent()) return found;
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.INFO, "FellesVisuals NetEase lyrics lookup failed: " + error.getMessage());
        }
        return Optional.empty();
    }

    private boolean throttle(long ticket) throws InterruptedException {
        if (superseded(ticket)) return false;
        long now = clock.getAsLong();
        if (now < nextRequestAtMs) sleeper.sleep(nextRequestAtMs - now);
        if (superseded(ticket)) return false;
        nextRequestAtMs = Math.max(now, nextRequestAtMs) + MIN_REQUEST_INTERVAL_MS;
        return true;
    }

    @Override public void close() {
        cancelPending();
        worker.shutdownNow();
        try { worker.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
}
