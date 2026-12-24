package dev.felle.visuals.cosmetics.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Offline checks. No Fabric initialization, network, player account or private configuration required. */
public final class SyncClientTests {
    public static void main(String[] args) {
        assert SyncClientTests.class.getResource("/fellesvisuals-sync.properties") == null;
        UUID player = UUID.randomUUID();
        FakeSession session = new FakeSession(player);
        SyncClient.Provider provider = () -> session;
        assert SyncClient.select(List.of(), player) == null;
        assert SyncClient.select(List.of(provider, provider), player) == null;
        assert SyncClient.select(List.of(provider), null) == null;
        assert SyncClient.select(List.of(() -> null), player) == null;
        assert SyncClient.select(List.of(() -> { throw new IllegalStateException("private details"); }), player) == null;
        assert SyncClient.select(List.of(provider), UUID.randomUUID()) == null;
        assert session.writes == 0;

        SyncClient client = SyncClient.select(List.of(provider), player);
        assert client != null && client == SyncClient.select(List.of(provider), player);
        JsonObject data = new JsonObject();
        client.putLoadout(data).join();
        assert session.writes == 1 && session.data == data;
        assert client.getStamps(List.of(player)).join().isEmpty();
        assert client.getLoadouts(List.of(player)).join().isEmpty();
        assert client.hasFile("a").join();
        assert client.getFile("a").join()[0] == 42;
        assert client.getPreset("Ab3x9K2q").join() == data;
        rejected(client.putPreset("Ab3x9K2q", "test", "example", data));
        rejected(client.putFile("a", "cape", new byte[0]));

        session.pending = new CompletableFuture<>();
        var afterLogout = client.getFile("a");
        assert SyncClient.select(List.of(provider), null) == null;
        session.pending.complete(new byte[] {1});
        rejected(afterLogout);
        rejected(client.putLoadout(data));
        SyncClient next = SyncClient.select(List.of(provider), player);
        assert next != null && next != client;
        rejected(client.putLoadout(data));
        assert session.writes == 1;
        session.pending = new CompletableFuture<>();
        var afterRotation = next.getFile("a");
        FakeSession replacement = new FakeSession(player);
        assert SyncClient.select(List.of(() -> replacement), player) != next;
        session.pending.complete(new byte[] {2});
        rejected(afterRotation);
        assert SyncClient.select(List.of(provider), UUID.randomUUID()) == null;
        rejected(next.putLoadout(data));
        assert session.writes == 1;
        rowChecks(player);
        loadoutChecks();
    }

    private static void rowChecks(UUID player) {
        JsonObject row = new JsonObject();
        row.addProperty("uuid", player.toString());
        row.addProperty("updated_at", "today");
        assert CosmeticSync.readRow(row, List.of(player), false) != null;
        assert CosmeticSync.readRow(row, List.of(UUID.randomUUID()), false) == null;
        assert CosmeticSync.readRow(row, List.of(player), true) == null;
        JsonObject data = new JsonObject();
        row.add("data", data);
        assert CosmeticSync.readRow(row, List.of(player), true) == null;
        data.add("settings", new JsonObject());
        assert CosmeticSync.readRow(row, List.of(player), true) != null;
        assert CosmeticSync.readRow(row, List.of(UUID.randomUUID()), true) == null;
        row.addProperty("updated_at", false);
        assert CosmeticSync.readRow(row, List.of(player), true) == null;
        row.addProperty("updated_at", "today");
        row.addProperty("uuid", "bad");
        assert CosmeticSync.readRow(row, List.of(player), true) == null;
    }

    private static void loadoutChecks() {
        SkySettings own = new SkySettings();
        own.capeEnabled = true;
        own.capeName = "private-image.png";
        own.capeThemeChoice = "GALAXY";
        own.cosmeticColors.put("private-choice", 123);
        HatSettings hats = new HatSettings();
        hats.enabled = true;
        hats.selected = "custom:private-model";
        int withheld = 0;
        for (var style : dev.felle.visuals.cosmetics.CosmeticStyle.values()) if (style.celestial()) {
            SkySettings preview = new SkySettings();
            preview.capeEnabled = preview.wingsEnabled = preview.bandanaEnabled = preview.auraEnabled = true;
            preview.capeTheme = preview.wingsPattern = preview.bandanaPattern = preview.collectionAura = style.name();
            JsonObject shared = CosmeticSync.wornLoadout(preview, hats, false).getAsJsonObject("settings");
            // FClient manages this collection by account: a private piece is never told to other players.
            if (dev.felle.visuals.cosmetics.SkyCollection.privateStyle(style.name())) {
                assert !shared.toString().contains(style.name()) && !shared.has("capeEnabled") && !shared.has("wingsEnabled")
                    && !shared.has("bandanaEnabled") && !shared.has("auraEnabled") : shared;
                withheld++;
                continue;
            }
            assert shared.get("capeEnabled").getAsBoolean() && style.name().equals(shared.get("capeTheme").getAsString()) : shared;
            assert shared.get("wingsEnabled").getAsBoolean() && style.name().equals(shared.get("wingsPattern").getAsString()) : shared;
            assert shared.get("bandanaEnabled").getAsBoolean() && style.name().equals(shared.get("bandanaPattern").getAsString()) : shared;
            assert shared.get("auraEnabled").getAsBoolean() && style.name().equals(shared.get("collectionAura").getAsString()) : shared;
        }
        assert withheld == (dev.felle.visuals.Combined.FCLIENT ? 15 : 0) : "Private collection pieces: " + withheld;
        JsonObject custom = CosmeticSync.wornLoadout(own, hats, true);
        assert !custom.has("hat") && !custom.toString().contains("private");
        assert !custom.toString().contains("GALAXY");
        assert custom.getAsJsonObject("settings").get("capeEnabled").getAsBoolean();
        assert !CosmeticSync.wornLoadout(own, hats, false).toString().contains("private");
        own.capeName = "Black Velvet.png";
        own.enableImperfection = true;
        hats.selected = HatSettings.STRAW;
        JsonObject visible = CosmeticSync.wornLoadout(own, hats, false);
        assert visible.getAsJsonObject("hat").get("selected").getAsString().equals(hats.selected);
        assert visible.getAsJsonObject("settings").get("capeName").getAsString().equals(own.capeName);
        own.hideCapes = own.hideHats = true;
        JsonObject hidden = CosmeticSync.wornLoadout(own, hats, false);
        assert !hidden.has("hat") && !hidden.getAsJsonObject("settings").has("capeName");
        // No local test item can be advertised, including when both privileges are present.
        dev.felle.visuals.cosmetics.FounderEffects.register(() -> true);
        dev.felle.visuals.cosmetics.SkyCollection.registerOwner(() -> true);
        for (var gear : dev.felle.visuals.cosmetics.BackGear.values()) {
            own.wearOnBack(gear.slot);
            if (own.shieldEnabled) own.shieldStyle = gear.name();
            else own.weaponStyle = gear.name();
            JsonObject geared = CosmeticSync.wornLoadout(own, hats, false).getAsJsonObject("settings");
            assert !geared.has("weaponEnabled") && !geared.has("weaponStyle") && !geared.has("gearColors");
            assert geared.has("shieldStyle") != gear.privatePiece() && geared.has("shieldEnabled") != gear.privatePiece();
        }
        dev.felle.visuals.cosmetics.SkyCollection.registerOwner(() -> false);
        dev.felle.visuals.cosmetics.FounderEffects.register(() -> false);
        own.wearOnBack(dev.felle.visuals.cosmetics.CosmeticCategory.SHIELD);
        own.shieldStyle = "VANGUARD_SHIELD";
        assert !CosmeticSync.wornLoadout(own, hats, false).getAsJsonObject("settings").has("shieldEnabled");
    }

    private static void rejected(CompletableFuture<?> request) {
        try {
            request.join();
            throw new AssertionError("Expected failed sync request");
        } catch (CompletionException expected) {
            for (Throwable error = expected; error != null; error = error.getCause())
                assert !error.toString().contains("private details");
        }
    }

    private static final class FakeSession implements SyncClient.Session {
        private final UUID player;
        int writes;
        JsonObject data;
        CompletableFuture<byte[]> pending;

        FakeSession(UUID player) { this.player = player; }
        public UUID authenticatedPlayer() { return player; }
        public CompletableFuture<Void> putLoadout(JsonObject data) {
            writes++;
            this.data = data;
            return CompletableFuture.completedFuture(null);
        }
        public CompletableFuture<JsonArray> getLoadouts(Collection<UUID> players) {
            return CompletableFuture.completedFuture(new JsonArray());
        }
        public CompletableFuture<JsonArray> getStamps(Collection<UUID> players) {
            return CompletableFuture.completedFuture(new JsonArray());
        }
        public CompletableFuture<Boolean> hasFile(String hash) {
            return CompletableFuture.completedFuture(true);
        }
        public CompletableFuture<byte[]> getFile(String hash) {
            return pending == null ? CompletableFuture.completedFuture(new byte[] {42}) : pending;
        }
        public CompletableFuture<Void> putFile(String hash, String kind, byte[] bytes) {
            throw new IllegalStateException("private details");
        }
        public CompletableFuture<Void> putPreset(String code, String kind, String name, JsonObject data) {
            return CompletableFuture.failedFuture(new IllegalStateException("private details"));
        }
        public CompletableFuture<JsonObject> getPreset(String code) {
            return CompletableFuture.completedFuture(data);
        }
    }
}
