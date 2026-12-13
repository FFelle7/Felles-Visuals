package dev.felle.visuals.music.media.windows;

import com.sun.jna.Memory;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.felle.visuals.music.media.MediaProviderException;
import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSessionProvider;
import dev.felle.visuals.music.media.MediaSourceKind;
import dev.felle.visuals.music.media.PlaybackStatus;
import dev.felle.visuals.music.media.windows.WinRt.ComObject;
import dev.felle.visuals.music.media.windows.WinRt.WinRtException;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Windows 10 (1809+) / 11 media sessions via {@code GlobalSystemMediaTransportControlsSessionManager}.
 * Thread-confined: the polling thread initialises its own multithreaded apartment on first use.
 */
public final class WindowsMediaSessionProvider implements MediaSessionProvider {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final String MANAGER_CLASS = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager";
    private static final Guid.IID IID_MANAGER_STATICS = new Guid.IID("{2050C4EE-11A0-57DE-AED7-C97C70338245}");
    private static final int MAX_SESSIONS = 16;
    private static final int MAX_ARTWORK_BYTES = 4 * 1024 * 1024;

    // IGlobalSystemMediaTransportControlsSessionManager
    private static final int MANAGER_GET_CURRENT_SESSION = 6, MANAGER_GET_SESSIONS = 7;
    // IVectorView<T>
    private static final int VECTOR_GET_AT = 6, VECTOR_SIZE = 7;
    // IGlobalSystemMediaTransportControlsSession
    private static final int SESSION_APP_ID = 6, SESSION_MEDIA_PROPERTIES_ASYNC = 7, SESSION_TIMELINE = 8, SESSION_PLAYBACK_INFO = 9;
    // ...MediaProperties
    private static final int PROPS_TITLE = 6, PROPS_ARTIST = 9, PROPS_ALBUM = 10, PROPS_THUMBNAIL = 15;
    // ...TimelineProperties
    private static final int TIMELINE_START = 6, TIMELINE_END = 7, TIMELINE_POSITION = 10, TIMELINE_UPDATED = 11;
    // ...PlaybackInfo, IReference<double>, IRandomAccessStreamReference, IStream
    private static final int INFO_STATUS = 7, INFO_RATE = 10, REFERENCE_VALUE = 6, STREAM_REF_OPEN_READ_ASYNC = 6, ISTREAM_READ = 3;

    private boolean apartmentInitialized;
    private ComObject manager;
    private volatile String status = "Waiting for Windows media sessions";

    @Override public boolean isSupported() { return true; }
    @Override public String status() { return status; }

    @Override public List<MediaSession> poll() throws MediaProviderException {
        try {
            ComObject sessionManager = manager();
            String currentAppId = null;
            try (ComObject current = sessionManager.getObject(MANAGER_GET_CURRENT_SESSION)) {
                if (current != null) currentAppId = current.getString(SESSION_APP_ID);
            }
            List<MediaSession> result = new ArrayList<>();
            Map<String, Integer> ordinals = new HashMap<>();
            try (ComObject sessions = sessionManager.getObject(MANAGER_GET_SESSIONS)) {
                int size = sessions == null ? 0 : Math.min(sessions.getInt(VECTOR_SIZE), MAX_SESSIONS);
                for (int i = 0; i < size; i++) {
                    try (ComObject session = sessions.getObject(VECTOR_GET_AT, i)) {
                        if (session != null) result.add(readSession(session, currentAppId, ordinals));
                    } catch (WinRtException error) {
                        // A session can vanish mid-enumeration (app closed); skip just that one.
                        LOGGER.log(Level.FINE, "Skipping media session", error);
                    }
                }
            }
            status = result.isEmpty() ? "No media is playing in any app" : "Windows media sessions connected";
            return List.copyOf(result);
        } catch (WinRtException | LinkageError error) {
            releaseManager();
            status = "Windows media sessions unavailable: " + error.getMessage();
            throw new MediaProviderException(status, error);
        }
    }

    private MediaSession readSession(ComObject session, String currentAppId, Map<String, Integer> ordinals) {
        String appId = session.getString(SESSION_APP_ID);
        int ordinal = ordinals.merge(appId, 1, Integer::sum) - 1;
        String id = ordinal == 0 ? appId : appId + "#" + ordinal;

        PlaybackStatus playback = PlaybackStatus.CLOSED;
        double rate = 1.0;
        try (ComObject info = session.getObject(SESSION_PLAYBACK_INFO)) {
            if (info != null) {
                playback = PlaybackStatus.fromWindows(info.getInt(INFO_STATUS));
                try (ComObject rateReference = info.getObject(INFO_RATE)) {
                    if (rateReference != null) rate = rateReference.getDouble(REFERENCE_VALUE);
                }
            }
        }

        long start = 0, end = 0, position = 0, updated = 0;
        try (ComObject timeline = session.getObject(SESSION_TIMELINE)) {
            if (timeline != null) {
                start = WinRt.ticksToMillis(timeline.getLong(TIMELINE_START));
                end = WinRt.ticksToMillis(timeline.getLong(TIMELINE_END));
                position = WinRt.ticksToMillis(timeline.getLong(TIMELINE_POSITION));
                updated = WinRt.dateTimeToEpochMillis(timeline.getLong(TIMELINE_UPDATED));
            }
        }

        String title = "", artist = "", album = "";
        try (ComObject operation = session.getObject(SESSION_MEDIA_PROPERTIES_ASYNC);
             ComObject properties = operation == null ? null : WinRt.await(operation, 1500, "TryGetMediaPropertiesAsync")) {
            if (properties != null) {
                title = properties.getString(PROPS_TITLE);
                artist = properties.getString(PROPS_ARTIST);
                album = properties.getString(PROPS_ALBUM);
            }
        }

        boolean timeline = end > start;
        return new MediaSession(id, appId, MediaSourceKind.fromAppId(appId), appId.equals(currentAppId), playback,
                title, artist, album, timeline ? end - start : 0, Math.max(0, position - start), updated, rate, timeline);
    }

    @Override public Optional<byte[]> readArtwork(String sessionId) {
        try (ComObject sessions = manager().getObject(MANAGER_GET_SESSIONS)) {
            if (sessions == null) return Optional.empty();
            Map<String, Integer> ordinals = new HashMap<>();
            int size = Math.min(sessions.getInt(VECTOR_SIZE), MAX_SESSIONS);
            for (int i = 0; i < size; i++) {
                try (ComObject session = sessions.getObject(VECTOR_GET_AT, i)) {
                    if (session == null) continue;
                    String appId = session.getString(SESSION_APP_ID);
                    int ordinal = ordinals.merge(appId, 1, Integer::sum) - 1;
                    if (sessionId.equals(ordinal == 0 ? appId : appId + "#" + ordinal)) return readThumbnail(session);
                }
            }
        } catch (WinRtException | LinkageError error) {
            LOGGER.log(Level.FINE, "Could not read album art", error);
        }
        return Optional.empty();
    }

    private static Optional<byte[]> readThumbnail(ComObject session) {
        try (ComObject operation = session.getObject(SESSION_MEDIA_PROPERTIES_ASYNC);
             ComObject properties = operation == null ? null : WinRt.await(operation, 1500, "TryGetMediaPropertiesAsync");
             ComObject reference = properties == null ? null : properties.getObject(PROPS_THUMBNAIL);
             ComObject open = reference == null ? null : reference.getObject(STREAM_REF_OPEN_READ_ASYNC);
             ComObject stream = open == null ? null : WinRt.await(open, 3000, "OpenReadAsync")) {
            if (stream == null) return Optional.empty();
            PointerByReference out = new PointerByReference();
            WinRt.check(WinRt.Shcore.INSTANCE.CreateStreamOverRandomAccessStream(stream.pointer, new Guid.REFIID(WinRt.IID_ISTREAM), out),
                    "CreateStreamOverRandomAccessStream");
            try (ComObject istream = new ComObject(out.getValue())) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
                Memory buffer = new Memory(64 * 1024);
                IntByReference read = new IntByReference();
                while (bytes.size() < MAX_ARTWORK_BYTES) {
                    WinRt.check(istream.invoke(ISTREAM_READ, buffer, (int) buffer.size(), read), "IStream.Read");
                    int count = read.getValue();
                    if (count <= 0) break;
                    bytes.write(buffer.getByteArray(0, count), 0, count);
                }
                return bytes.size() == 0 || bytes.size() >= MAX_ARTWORK_BYTES ? Optional.empty() : Optional.of(bytes.toByteArray());
            }
        }
    }

    private ComObject manager() {
        if (!apartmentInitialized) {
            int result = WinRt.Combase.INSTANCE.RoInitialize(WinRt.RO_INIT_MULTITHREADED);
            if (result < 0 && result != WinRt.RPC_E_CHANGED_MODE) WinRt.check(result, "RoInitialize");
            apartmentInitialized = true;
        }
        if (manager == null) {
            try (ComObject statics = WinRt.activationFactory(MANAGER_CLASS, IID_MANAGER_STATICS);
                 ComObject request = statics.getObject(6)) {
                manager = WinRt.await(request, 5000, "RequestAsync");
                if (manager == null) throw new WinRtException("RequestAsync returned no manager", 0x80004005);
            }
        }
        return manager;
    }

    private void releaseManager() {
        if (manager == null) return;
        try { manager.close(); }
        catch (RuntimeException ignored) { /* the broker may already be gone */ }
        manager = null;
    }

    @Override public void close() {
        releaseManager();
        if (apartmentInitialized) {
            apartmentInitialized = false;
            try { WinRt.Combase.INSTANCE.RoUninitialize(); }
            catch (RuntimeException | LinkageError ignored) { /* shutting down */ }
        }
        status = "Stopped";
    }
}
