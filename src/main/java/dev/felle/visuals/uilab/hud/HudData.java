package dev.felle.visuals.uilab.hud;

import dev.felle.visuals.weather.WeatherController;

import java.lang.ref.WeakReference;
import java.time.LocalTime;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Everything the widgets show, sampled once a game tick (20 a second) rather than every frame, plus the few things that
 * only arrive as events: clicks, confirmed hits, totem pops and the server's clock.
 */
public final class HudData implements HudTemplate.Values {
    public static final HudData INSTANCE = new HudData();

    private static final int CLICKS = 64;
    private static final long COMBAT_MILLIS = 8000, COMBO_MILLIS = 3000, TARGET_MILLIS = 4000;

    /** Click times in a ring, left and right button: counting the last second needs no allocation. */
    private final long[] left = new long[CLICKS], right = new long[CLICKS];
    private int leftAt, rightAt;

    private final it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap pops = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
    private final it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap attackReach = new it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap();
    private long lastHit, lastCombat, targetSeen, timeNanos;
    private long timeTicks = Long.MIN_VALUE;
    // The sample identifies a level without keeping a disconnected world alive.
    private WeakReference<Object> level;
    private long revision;
    private LivingEntity target;
    private Vec3 lastPosition;

    int fps, ping, x, y, z, cpsl, cpsr, combo, light, memory, memoryMax, health, hunger, armor, held = -1, mypops, targetpops;
    int targethp, targetmax, daytimeMinutes, clockMinutes;
    final int[] durability = {-1, -1, -1, -1};
    float yaw, pitch, speed, reach, tps = 20, targetdist;
    final SpeedHistory pace = new SpeedHistory();
    String weather = "Clear", wind = "Calm";
    float windYaw;
    String facing = "N", biome = "", server = "", targetName = "";
    boolean sneaking, sprinting, onGround, flying, combat, inWorld;

    private HudData() {}

    /** Menus and previews before a world: plausible numbers so widgets have a shape. */
    private void sample() {
        fps = 240; ping = 24; x = 128; y = 64; z = -312; facing = "NE"; biome = "Plains"; speed = 5.61f; reach = 2.94f;
        cpsl = 9; cpsr = 5; combo = 3; tps = 20; memory = 34; memoryMax = 4096; light = 15; health = 20; hunger = 20; armor = 20;
        targetName = "Target"; targethp = 14; targetmax = 20; targetdist = 2.6f; mypops = 1; targetpops = 2;
        for (int i = 0; i < 4; i++) durability[i] = 80 - i * 20;
        held = 64;
    }

    /** Changes whenever a new set of values is available to template previews. */
    public long revision() { return revision; }

    public void tick(Minecraft client) {
        syncLevel(client.level);
        revision++;
        LocalPlayer player = client.player;
        LocalTime now = LocalTime.now();
        clockMinutes = now.getHour() * 60 + now.getMinute();
        if (player == null || client.level == null) {
            inWorld = false;
            sample();
            return;
        }
        inWorld = true;
        long millis = System.currentTimeMillis();
        fps = client.getFps();
        var connection = client.getConnection();
        PlayerInfo info = connection == null ? null : connection.getPlayerInfo(player.getUUID());
        ping = info == null ? 0 : info.getLatency();
        x = Mth.floor(player.getX());
        y = Mth.floor(player.getY());
        z = Mth.floor(player.getZ());
        yaw = Mth.wrapDegrees(player.getYRot());
        pitch = player.getXRot();
        facing = direction(yaw);
        Vec3 position = player.position();
        speed = lastPosition == null ? 0 : (float) (Math.hypot(position.x - lastPosition.x, position.z - lastPosition.z) * 20);
        if (speed > 200) speed = 0;
        pace.add(speed);
        for (var widget : HudRuntime.profile().widgets) {
            if (widget.visible && widget.type == HudProfile.Type.WEATHER) {
                updateWeather(client);
                break;
            }
        }
        lastPosition = position;
        cpsl = recent(left, millis);
        cpsr = recent(right, millis);
        if (millis - lastHit > COMBO_MILLIS) combo = 0;
        Runtime runtime = Runtime.getRuntime();
        memoryMax = (int) (runtime.maxMemory() >> 20);
        memory = (int) ((runtime.totalMemory() - runtime.freeMemory()) * 100 / Math.max(1, runtime.maxMemory()));
        BlockPos at = player.blockPosition();
        biome = client.level.getBiome(at).unwrapKey().map(key -> pretty(key.identifier().getPath())).orElse("");
        light = client.level.getMaxLocalRawBrightness(at);
        long day = Math.floorMod(client.level.getOverworldClockTime() + 6000, 24000L);
        daytimeMinutes = (int) (day * 1440 / 24000);
        var current = client.getCurrentServer();
        server = current == null ? "Singleplayer" : current.ip;
        health = Mth.ceil(player.getHealth() + player.getAbsorptionAmount());
        hunger = player.getFoodData().getFoodLevel();
        armor = player.getArmorValue();
        durability[0] = durability(player.getItemBySlot(EquipmentSlot.HEAD));
        durability[1] = durability(player.getItemBySlot(EquipmentSlot.CHEST));
        durability[2] = durability(player.getItemBySlot(EquipmentSlot.LEGS));
        durability[3] = durability(player.getItemBySlot(EquipmentSlot.FEET));
        held = durability(player.getMainHandItem());
        sneaking = player.isCrouching();
        sprinting = player.isSprinting();
        onGround = player.onGround();
        flying = player.getAbilities().flying;
        combat = millis - lastCombat < COMBAT_MILLIS;
        mypops = pops.get(player.getId());
        if (client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity living) {
            target = living;
            targetSeen = millis;
        }
        if (target != null && (target.isRemoved() || !target.isAlive() || millis - targetSeen > TARGET_MILLIS)) target = null;
        if (target == null) {
            targetName = ""; targethp = 0; targetmax = 0; targetdist = 0; targetpops = 0;
        } else {
            targetName = target.getName().getString();
            targethp = Mth.ceil(target.getHealth() + target.getAbsorptionAmount());
            targetmax = Mth.ceil(target.getMaxHealth());
            targetdist = player.distanceTo(target);
            targetpops = pops.get(target.getId());
        }
    }

    private void reset(Object next) {
        level = next == null ? null : new WeakReference<>(next);
        revision++;
        fps = 0;
        suspend();
        pace.clear();
        pops.clear();
        attackReach.clear();
        java.util.Arrays.fill(left, 0);
        java.util.Arrays.fill(right, 0);
        leftAt = rightAt = cpsl = cpsr = 0;
        lastCombat = lastHit = targetSeen = 0;
        combo = mypops = targetpops = 0;
        combat = sneaking = sprinting = onGround = flying = false;
        speed = reach = targetdist = 0;
        target = null;
        server = biome = targetName = "";
        targethp = targetmax = 0;
        tps = 20;
        timeTicks = Long.MIN_VALUE;
    }

    /** Run even when widgets are disabled so a disconnect releases the old level and target. */
    boolean syncLevel(Object current) {
        if (sameLevel(current)) return false;
        reset(current);
        return true;
    }

    private boolean sameLevel(Object current) {
        // A cleared weak reference still needs the disconnect cleanup exactly once.
        return current == null ? level == null : level != null && level.refersTo(current);
    }

    boolean live(Object current) { return inWorld && sameLevel(current); }

    void suspend() {
        inWorld = false;
        lastPosition = null; // Never count the whole hidden interval as a single tick of movement.
    }

    public LivingEntity target() { return target; }

    /** How many of {@code item} the player carries, counting the offhand. */
    public static int count(Inventory inventory, Item item) {
        int total = 0;
        for (int slot = 0, size = inventory.getContainerSize(); slot < size; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    /** Remaining durability in percent, or -1 for things that do not wear. */
    private static int durability(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem()) return -1;
        return Math.max(0, (stack.getMaxDamage() - stack.getDamageValue()) * 100 / Math.max(1, stack.getMaxDamage()));
    }

    // ------------------------------------------------------------------ events

    public void click(boolean attack) {
        long now = System.currentTimeMillis();
        if (attack) {
            left[leftAt] = now;
            leftAt = (leftAt + 1) % CLICKS;
        } else {
            right[rightAt] = now;
            rightAt = (rightAt + 1) % CLICKS;
        }
    }

    private static int recent(long[] ring, long now) {
        int count = 0;
        for (long time : ring) if (time > now - 1000) count++;
        return count;
    }

    /** The player swung at an entity: remember how far it was, for when the server confirms the hit. */
    public void attacked(Entity player, Entity victim) {
        if (attackReach.size() > 64) attackReach.clear();
        Vec3 eye = player.getEyePosition();
        attackReach.put(victim.getId(), (float) Math.sqrt(victim.getBoundingBox().distanceToSqr(eye)));
    }

    /** The server reports damage: our confirmed hits build the combo, damage to us ends it. */
    public void damaged(int victim, int cause) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        long now = System.currentTimeMillis();
        if (victim == client.player.getId()) {
            combo = 0;
            lastCombat = now;
        } else if (cause == client.player.getId()) {
            combo = now - lastHit > COMBO_MILLIS ? 1 : combo + 1;
            lastHit = lastCombat = now;
            if (attackReach.containsKey(victim)) reach = attackReach.get(victim);
        }
    }

    /** When the server last confirmed a hit of ours, in {@link System#currentTimeMillis}. */
    public long lastHitMillis() { return lastHit; }

    public void totem(int entity) {
        if (pops.size() > 256) pops.clear();
        pops.addTo(entity, 1);
    }

    /** The server sends its game time about once a second; the rate it advances at is its TPS. */
    public void serverTime(long gameTime) {
        long now = System.nanoTime();
        if (timeTicks != Long.MIN_VALUE && gameTime > timeTicks && now > timeNanos) {
            float measured = (float) ((gameTime - timeTicks) / ((now - timeNanos) / 1e9));
            tps += (Math.clamp(measured, 0, 20) - tps) * 0.35f;
        }
        timeTicks = gameTime;
        timeNanos = now;
    }

    // ------------------------------------------------------------------ template variables

    @Override public boolean known(String name) {
        return switch (name) {
            case "fps", "ping", "x", "y", "z", "facing", "yaw", "pitch", "speed", "cps", "cpsl", "cpsr", "combo", "reach", "tps",
                    "mem", "memmax", "biome", "light", "daytime", "clock", "server", "health", "hunger", "armor", "totems", "pearls",
                    "gapples", "egapples", "arrows", "crystals", "obsidian", "anchors", "glowstone", "xpbottles", "helmet", "chest",
                    "legs", "boots", "held", "mypops", "target", "targethp", "targetdist", "targetpops", "sneaking", "sprinting",
                    "combat", "onground", "flying", "free", "coords", "version", "memory_used" -> true;
            default -> false;
        };
    }

    @Override public double number(String name) {
        return switch (name) {
            case "fps" -> fps;
            case "ping" -> ping;
            case "x" -> x;
            case "y" -> y;
            case "z" -> z;
            case "yaw" -> Math.round(yaw);
            case "pitch" -> Math.round(pitch);
            case "speed" -> speed;
            case "cps", "cpsl" -> cpsl;
            case "cpsr" -> cpsr;
            case "combo" -> combo;
            case "reach" -> reach;
            case "tps" -> Math.round(tps * 10) / 10.0;
            case "mem" -> memory;
            case "memmax" -> memoryMax;
            case "light" -> light;
            case "health" -> health;
            case "hunger" -> hunger;
            case "armor" -> armor;
            case "totems" -> carried(Items.TOTEM_OF_UNDYING);
            case "pearls" -> carried(Items.ENDER_PEARL);
            case "gapples" -> carried(Items.GOLDEN_APPLE);
            case "egapples" -> carried(Items.ENCHANTED_GOLDEN_APPLE);
            case "arrows" -> carried(Items.ARROW) + carried(Items.SPECTRAL_ARROW) + carried(Items.TIPPED_ARROW);
            case "crystals" -> carried(Items.END_CRYSTAL);
            case "obsidian" -> carried(Items.OBSIDIAN);
            case "anchors" -> carried(Items.RESPAWN_ANCHOR);
            case "glowstone" -> carried(Items.GLOWSTONE);
            case "xpbottles" -> carried(Items.EXPERIENCE_BOTTLE);
            case "helmet" -> durability[0];
            case "chest" -> durability[1];
            case "legs" -> durability[2];
            case "boots" -> durability[3];
            case "held" -> held;
            case "mypops" -> mypops;
            case "targethp" -> targethp;
            case "targetdist" -> targetdist;
            case "targetpops" -> targetpops;
            case "daytime" -> daytimeMinutes;
            case "clock" -> clockMinutes;
            case "sneaking" -> sneaking ? 1 : 0;
            case "sprinting" -> sprinting ? 1 : 0;
            case "combat" -> combat ? 1 : 0;
            case "onground" -> onGround ? 1 : 0;
            case "flying" -> flying ? 1 : 0;
            case "free" -> freeSlots();
            case "memory_used" -> (long) memory * memoryMax / 100;
            case "target" -> targetName.isEmpty() ? 0 : 1;
            default -> 0;
        };
    }

    /** Empty slots in the 36 of the inventory. */
    private static int freeSlots() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return 20;
        int free = 0;
        for (int i = 0; i < 36; i++) if (client.player.getInventory().getItem(i).isEmpty()) free++;
        return free;
    }

    private static int carried(Item item) {
        Minecraft client = Minecraft.getInstance();
        return client.player == null ? 3 : count(client.player.getInventory(), item);
    }

    @Override public String text(String name) {
        return switch (name) {
            case "fps" -> fps > 0 ? Integer.toString(fps) : "—";
            case "facing" -> facing;
            case "coords" -> x + " " + y + " " + z;
            case "version" -> net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("minecraft")
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
            case "biome" -> biome;
            case "server" -> server;
            case "target" -> targetName;
            case "daytime" -> time(daytimeMinutes);
            case "clock" -> time(clockMinutes);
            case "speed" -> decimals(speed, 2);
            case "reach" -> reach <= 0 ? "-" : decimals(reach, 2);
            case "targetdist" -> decimals(targetdist, 1);
            case "tps" -> decimals(tps, 1);
            case "helmet", "chest", "legs", "boots", "held" -> {
                int v = (int) number(name);
                yield v < 0 ? "-" : v + "%";
            }
            case "sneaking", "sprinting", "combat", "onground", "flying" -> number(name) != 0 ? "yes" : "no";
            default -> Long.toString(Math.round(number(name)));
        };
    }

    private static String time(int minutes) {
        return (minutes / 60 < 10 ? "0" : "") + minutes / 60 + (minutes % 60 < 10 ? ":0" : ":") + minutes % 60;
    }

    private static String decimals(float value, int places) {
        return String.format(Locale.ROOT, places == 1 ? "%.1f" : "%.2f", value);
    }

    private void updateWeather(Minecraft client) {
        var level = client.level;
        boolean wet = level.canHaveWeather() && level.getRainLevel(1f) > 0.1f;
        var precipitation = wet ? level.getPrecipitationAt(client.player.blockPosition()) : null;
        weather = !level.canHaveWeather() ? "Sheltered"
            : precipitation == net.minecraft.world.level.biome.Biome.Precipitation.SNOW
                ? (WeatherController.blizzard() > 0.45f ? "Blizzard" : "Snow")
            : precipitation == net.minecraft.world.level.biome.Biome.Precipitation.RAIN
                ? (WeatherController.storm() > 0.45f ? "Thunderstorm" : "Rain") : "Clear";
        windYaw = (float) Math.toDegrees(Math.atan2(-WeatherController.windDirX(), WeatherController.windDirZ()));
        float strength = WeatherController.windStrength();
        wind = strength < 0.10f ? "Calm" : strength < 0.39f ? "Breeze" : strength < 0.82f ? "Windy" : "Gale";
    }

    private static String direction(float yaw) {
        // Minecraft's yaw 0 faces south, 90 west.
        String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        return names[Math.floorMod(Math.round(yaw / 45f), 8)];
    }

    private static String pretty(String path) {
        StringBuilder out = new StringBuilder(path.length());
        boolean start = true;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '_') {
                out.append(' ');
                start = true;
            } else {
                out.append(start ? Character.toUpperCase(c) : c);
                start = false;
            }
        }
        return out.toString();
    }

    /** The registry item for an id, or air. */
    public static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id));
    }
}
