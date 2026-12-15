package dev.felle.visuals.cosmetics.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/** Optional authenticated cosmetics and preset service. Without an integration all cosmetics stay local. */
public final class SyncClient {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");

    /**
     * A trusted integration registers one fellesvisuals:sync Fabric entrypoint. This getter is polled on the
     * game thread. Return null while offline or signed out, otherwise the same session until sign-out or expiry.
     * The provider owns authentication, transport and revocation. Never read credentials from mod resources.
     */
    public interface Provider {
        Session currentSession();
    }

    /**
     * Bound to one authenticated player for its lifetime. Reject operations after expiry or revocation,
     * including asynchronous continuations. The service must derive the loadout owner from the verified
     * session, authorize each write and validate payloads, file sizes and hashes on the server.
     */
    public interface Session {
        UUID authenticatedPlayer();
        CompletableFuture<Void> putLoadout(JsonObject data);
        /** Rows with uuid, updated_at and data. */
        CompletableFuture<JsonArray> getLoadouts(Collection<UUID> players);
        /** Rows with uuid and updated_at. */
        CompletableFuture<JsonArray> getStamps(Collection<UUID> players);
        CompletableFuture<Boolean> hasFile(String hash);
        CompletableFuture<Void> putFile(String hash, String kind, byte[] bytes);
        /** Return null for an absent file. */
        CompletableFuture<byte[]> getFile(String hash);
        /** Create only, failing on a code collision. */
        CompletableFuture<Void> putPreset(String code, String kind, String name, JsonObject data);
        /** Return kind, name and data, or null for a missing preset. */
        CompletableFuture<JsonObject> getPreset(String code);
    }

    private static final class Installed {
        static final List<Provider> PROVIDERS = findProviders();

        private static List<Provider> findProviders() {
            try {
                return FabricLoader.getInstance().getEntrypoints("fellesvisuals:sync", Provider.class);
            } catch (RuntimeException | LinkageError unavailable) {
                LOGGER.warning("Cosmetics sync provider unavailable. Cosmetics will stay local.");
                return List.of();
            }
        }
    }

    private static volatile SyncClient active;
    private final Session session;
    private final UUID player;

    private SyncClient(Session session, UUID player) {
        this.session = session;
        this.player = player;
    }

    /** Called on the game thread. A change of identity or session invalidates queued work. */
    public static SyncClient get() {
        var mc = Minecraft.getInstance();
        return select(Installed.PROVIDERS, mc.player == null || mc.level == null ? null : mc.player.getUUID());
    }

    static synchronized SyncClient select(List<Provider> providers, UUID player) {
        try {
            if (player != null && providers.size() == 1) {
                Session current = providers.getFirst().currentSession();
                if (current != null && player.equals(current.authenticatedPlayer())) {
                    if (active == null || active.session != current || !player.equals(active.player))
                        active = new SyncClient(current, player);
                    return active;
                }
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // Provider exceptions can contain private transport details.
        }
        if (active != null) active = null;
        return null;
    }

    boolean isActive() { return active == this; }

    // Neither server error bodies nor provider exceptions should reach logs, chat or the effect guard.
    private <T> CompletableFuture<T> request(Supplier<CompletableFuture<T>> operation) {
        try {
            if (isActive()) {
                return operation.get().handle((value, error) -> {
                    if (error != null || !isActive()) throw new IllegalStateException("Sync request failed");
                    return value;
                }).orTimeout(20, TimeUnit.SECONDS);
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // Also handle synchronous provider failures without leaking the original exception.
        }
        return CompletableFuture.failedFuture(new IllegalStateException("Sync unavailable"));
    }

    CompletableFuture<Void> putLoadout(JsonObject data) {
        return request(() -> session.putLoadout(data));
    }

    CompletableFuture<JsonArray> getLoadouts(Collection<UUID> players) {
        return request(() -> session.getLoadouts(players));
    }

    CompletableFuture<JsonArray> getStamps(Collection<UUID> players) {
        return request(() -> session.getStamps(players));
    }

    CompletableFuture<Boolean> hasFile(String hash) {
        return request(() -> session.hasFile(hash));
    }

    CompletableFuture<Void> putFile(String hash, String kind, byte[] bytes) {
        return request(() -> session.putFile(hash, kind, bytes));
    }

    CompletableFuture<byte[]> getFile(String hash) {
        return request(() -> session.getFile(hash));
    }

    public CompletableFuture<Void> putPreset(String code, String kind, String name, JsonObject data) {
        return request(() -> session.putPreset(code, kind, name, data));
    }

    public CompletableFuture<JsonObject> getPreset(String code) {
        return request(() -> session.getPreset(code));
    }
}
