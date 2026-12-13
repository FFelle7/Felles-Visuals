package dev.felle.visuals.share;

import com.google.gson.JsonObject;
import dev.felle.visuals.cosmetics.sync.SyncClient;
import dev.felle.visuals.motion.MotionBlur;
import java.security.SecureRandom;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/**
 * Presets shared through chat. Sharing stores the look under a short code (in the same Supabase project as cosmetics
 * sync) and says one short line in chat, such as {@code [FV] Motion Blur "Smooth PvP" fv:mb:Ab3x9K2q}. Every copy of
 * the mod that shows such a line adds an [Apply] link; clicking it fetches the look, puts it on and offers [Undo].
 * The links use a custom click action that the mod handles itself, so nothing is sent to the server.
 */
public final class ChatShare {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Pattern TOKEN = Pattern.compile("fv:([a-z]{2,8}):([A-Za-z0-9]{8})");
    public static final Identifier APPLY = Identifier.fromNamespaceAndPath("fellesvisuals", "apply_preset");
    public static final Identifier UNDO = Identifier.fromNamespaceAndPath("fellesvisuals", "undo_preset");
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int CHAT_LIMIT = 256;

    /** The look replaced by the last Apply, for Undo. */
    private record Before(SharedLook look, JsonObject data, boolean motionEnabled) {}
    private static Before before;
    private static boolean busy;

    private ChatShare() {}

    // ------------------------------------------------------------------ sharing

    /** Stores this module's look and says it in chat. */
    public static void share(SharedLook look) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) { tell(Component.literal("Join a world or server to share a preset.")); return; }
        SyncClient client = SyncClient.get();
        if (client == null) { tell(Component.literal("Sharing is switched off (no sync settings).")); return; }
        if (busy) return;
        busy = true;
        JsonObject data = look.capture();
        String name = look.currentName();
        upload(client, look, name, data, 3).whenComplete((code, error) -> mc.execute(() -> {
            busy = false;
            if (error != null) {
                LOGGER.log(Level.WARNING, "Could not share a preset", error);
                tell(Component.literal("Could not share the preset; try again in a moment.").withStyle(ChatFormatting.RED));
                return;
            }
            if (mc.player == null) return;
            String token = " fv:" + look.id + ":" + code;
            String head = "[FV] " + look.title + " \"";
            int room = CHAT_LIMIT - head.length() - 1 - token.length();
            String shown = name.length() > room ? name.substring(0, Math.max(0, room - 1)) + "…" : name;
            mc.player.connection.sendChat(head + shown + "\"" + token);
        }));
    }

    private static java.util.concurrent.CompletableFuture<String> upload(SyncClient client, SharedLook look, String name, JsonObject data, int tries) {
        String code = code();
        return client.putPreset(code, look.id, name, data).thenApply(done -> code).exceptionallyCompose(error -> {
            // A taken code (or a passing hiccup): a fresh code, a couple of times.
            if (tries <= 1) return java.util.concurrent.CompletableFuture.failedFuture(error);
            return upload(client, look, name, data, tries - 1);
        });
    }

    private static String code() {
        StringBuilder out = new StringBuilder(8);
        for (int i = 0; i < 8; i++) out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return out.toString();
    }

    // ------------------------------------------------------------------ receiving

    /** Adds an [Apply] link after each shared preset in a chat line; other lines come back unchanged. */
    public static Component decorate(Component line) {
        if (line == null) return null;
        String text = line.getString();
        if (!text.contains("fv:")) return line;
        Matcher matcher = TOKEN.matcher(text);
        MutableComponent out = null;
        while (matcher.find()) {
            SharedLook look = SharedLook.byId(matcher.group(1));
            if (look == null) continue;
            if (out == null) out = line.copy();
            String payload = look.id + ":" + matcher.group(2);
            out.append(Component.literal(" [Apply]").withStyle(style -> style.withColor(0x8AB4FF).withUnderlined(true)
                .withClickEvent(new ClickEvent.Custom(APPLY, Optional.of(StringTag.valueOf(payload))))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Use this " + look.title + " preset\n")
                    .append(Component.literal("You can undo it right after.").withStyle(ChatFormatting.GRAY))))));
        }
        return out != null ? out : line;
    }

    /** Handles the mod's own chat links; false for every other click. */
    public static boolean handleClick(ClickEvent.Custom click) {
        if (APPLY.equals(click.id())) {
            click.payload().flatMap(tag -> tag.asString()).ifPresent(ChatShare::apply);
            return true;
        }
        if (UNDO.equals(click.id())) {
            undo();
            return true;
        }
        return false;
    }

    private static void apply(String payload) {
        int colon = payload.indexOf(':');
        if (colon < 0) return;
        SharedLook look = SharedLook.byId(payload.substring(0, colon));
        String code = payload.substring(colon + 1);
        SyncClient client = SyncClient.get();
        if (look == null || client == null || !code.matches("[A-Za-z0-9]{8}")) return;
        Minecraft mc = Minecraft.getInstance();
        client.getPreset(code).whenComplete((row, error) -> mc.execute(() -> {
            if (error != null) {
                LOGGER.log(Level.WARNING, "Could not fetch shared preset " + code, error);
                tell(Component.literal("Could not reach the preset server; try again in a moment.").withStyle(ChatFormatting.RED));
                return;
            }
            if (row == null || !look.id.equals(row.get("kind").getAsString())) {
                tell(Component.literal("That preset has expired or no longer exists.").withStyle(ChatFormatting.RED));
                return;
            }
            String name = row.has("name") ? row.get("name").getAsString() : "";
            Before previous = new Before(look, look.capture(), MotionBlur.CONFIG.enabled);
            try {
                look.apply(row.getAsJsonObject("data"));
            } catch (RuntimeException bad) {
                LOGGER.log(Level.WARNING, "Could not apply shared preset " + code, bad);
                tell(Component.literal("That preset could not be used with this version of the mod.").withStyle(ChatFormatting.RED));
                return;
            }
            before = previous;
            tell(Component.literal("Applied " + look.title + (name.isEmpty() ? "" : " \"" + name + "\"") + ". ")
                .append(Component.literal("[Undo]").withStyle(style -> style.withColor(0xFFB86B).withUnderlined(true)
                    .withClickEvent(new ClickEvent.Custom(UNDO, Optional.empty()))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("Put back your previous " + look.title + " settings"))))));
        }));
    }

    private static void undo() {
        Before previous = before;
        if (previous == null) { tell(Component.literal("Nothing to undo.")); return; }
        before = null;
        previous.look().apply(previous.data());
        if (previous.look() == SharedLook.MOTION) {
            MotionBlur.CONFIG.enabled = previous.motionEnabled();
            MotionBlur.save();
        }
        tell(Component.literal("Your previous " + previous.look().title + " settings are back."));
    }

    private static void tell(Component message) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[FV] ").withStyle(ChatFormatting.AQUA).append(message));
    }
}
