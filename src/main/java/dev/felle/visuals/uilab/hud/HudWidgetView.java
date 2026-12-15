package dev.felle.visuals.uilab.hud;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.uilab.GlassUi;
import dev.felle.visuals.uilab.UiSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * One widget on screen. {@link #refresh} runs once a tick and builds the text and measurements; {@link #paint} runs
 * every frame and only draws what is already built, in the widget's look ({@link HudProfile#look}).
 */
final class HudWidgetView {
    private static final int LINE = 10, KEY = 20, SLOT = 16;
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
    private static final String[] POINTS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
    private static final Identifier PANEL_SPRITE = Identifier.withDefaultNamespace("recipe_book/overlay_recipe");
    private static final Identifier KEY_SPRITE = Identifier.withDefaultNamespace("widget/button");
    private static final Identifier KEY_DOWN_SPRITE = Identifier.withDefaultNamespace("widget/button_highlighted");
    private static final Identifier SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot");

    /** A built piece of text and its width. */
    private record Label(FormattedCharSequence text, int width) {}

    final HudProfile.Widget widget;
    /** Unscaled size, including padding. */
    float width = 20, height = 10;
    /** Set when there is nothing to show right now (no effects, no target, no warning). */
    boolean empty = true;
    /** Set when this widget threw: it is left out for the rest of the session, the others carry on. */
    boolean broken;

    private HudTemplate template;
    private String parsed;
    private long signature = Long.MIN_VALUE;
    private int pad = 3;
    private Style font = Style.EMPTY;
    private final List<Label> lines = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private final List<Integer> colours = new ArrayList<>();
    private final List<ItemStack> stacks = new ArrayList<>();
    private final List<String> counts = new ArrayList<>();
    private final List<Identifier> sprites = new ArrayList<>();
    private Label[] keys;
    private String keyNames = "";
    private Label[] points;

    HudWidgetView(HudProfile.Widget widget) {
        this.widget = widget;
    }

    /** Forces the next refresh to rebuild (the look or the widget's options changed). */
    void invalidate() {
        signature = Long.MIN_VALUE;
        parsed = null;
        keyNames = "";
        points = null;
    }

    private static Style style(HudProfile.Typeface face) {
        if (face.id == null) return Style.EMPTY;
        String id = face.id;
        // Inter and Nunito have one definition per GUI scale, for a sharp atlas.
        if (face == HudProfile.Typeface.INTER || face == HudProfile.Typeface.NUNITO) {
            id += "_" + Math.clamp(Minecraft.getInstance().getWindow().getGuiScale(), 1, 6);
        }
        return Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(id)));
    }

    private Label label(Font measure, String text) {
        FormattedCharSequence built = Component.literal(text).withStyle(font).getVisualOrderText();
        return new Label(built, measure.width(built));
    }

    void refresh(Minecraft client, HudData data, boolean editing, HudProfile.Theme look) {
        Font measure = client.font;
        int nextPad = Math.round(look.padding);
        Style nextFont = style(look.font);
        if (pad != nextPad || !font.equals(nextFont)) invalidate();
        pad = nextPad;
        font = nextFont;
        empty = false;
        // Item stacks can only be made once a world has bound the item components; before that these show their name.
        if (client.level == null && (widget.type == HudProfile.Type.ITEMS || widget.type == HudProfile.Type.ARMOR
                || widget.type == HudProfile.Type.INVENTORY)) {
            stacks.clear();
            signature = Long.MIN_VALUE;
            empty = true;
            width = 60;
            height = 16;
            return;
        }
        switch (widget.type) {
            case TEXT -> text(measure, data);
            case KEYSTROKES -> keystrokeLayout(client, measure, data);
            case ITEMS -> items(client, measure);
            case ARMOR -> armor(client, measure);
            case EFFECTS -> effects(client, measure, editing);
            case COMPASS -> compassLayout(measure);
            case PACE, WEATHER -> instrumentLayout(measure, data);
            case TARGET -> target(measure, data, editing);
            case ALERTS -> alerts(client, measure, data, editing);
            case INVENTORY -> inventory(client, measure);
            case SCOREBOARD -> scoreboard(client, measure, editing);
        }
        if (empty && editing) {
            width = Math.max(width, measure.width(widget.name) + pad * 2);
            height = Math.max(height, LINE + pad * 2);
        }
    }

    void text(Font measure, HudData data) {
        if (template == null || !widget.text.equals(parsed)) {
            parsed = widget.text;
            template = HudTemplate.parse(parsed);
            signature = Long.MIN_VALUE;
        }
        long next = 17;
        for (String variable : template.variables()) {
            next = next * 31 + (data.known(variable) ? data.text(variable).hashCode() : 0);
        }
        if (next == signature) {
            // refresh resets the flag for all widget types, even when no new lines were built.
            empty = lines.isEmpty();
            return;
        }
        signature = next;
        lines.clear();
        float widest = 0;
        for (List<HudTemplate.Span> spans : template.render(data)) {
            var line = Component.empty();
            for (HudTemplate.Span span : spans) {
                var part = Component.literal(span.text()).withStyle(font);
                if (span.color() >= 0) part.withColor(span.color());
                line.append(part);
            }
            FormattedCharSequence sequence = line.getVisualOrderText();
            lines.add(new Label(sequence, measure.width(sequence)));
            widest = Math.max(widest, measure.width(sequence));
        }
        empty = lines.isEmpty();
        width = widest + pad * 2;
        height = lines.size() * LINE + pad * 2 - 2;
    }

    /** A key's short name as it is bound, so rebound keys show what is actually pressed. */
    private static String keyName(KeyMapping key) {
        String name = key.getTranslatedKeyMessage().getString()
                .replace("Left ", "").replace("Right ", "").replace("Button ", "M");
        if (name.equalsIgnoreCase("Control")) return "Ctrl";
        return name.length() > 6 ? name.substring(0, 5) + "." : name;
    }

    private void keystrokeLayout(Minecraft client, Font measure, HudData data) {
        var o = client.options;
        String left = widget.cps && data.cpsl > 0 ? Integer.toString(data.cpsl) : "LMB";
        String right = widget.cps && data.cpsr > 0 ? Integer.toString(data.cpsr) : "RMB";
        String[] names = {keyName(o.keyUp), keyName(o.keyLeft), keyName(o.keyDown), keyName(o.keyRight), left, right,
                keyName(o.keyShift), keyName(o.keySprint)};
        String joined = String.join("\n", names);
        if (!joined.equals(keyNames)) {
            keyNames = joined;
            keys = new Label[names.length];
            for (int i = 0; i < names.length; i++) keys[i] = label(measure, names[i]);
        }
        int gap = widget.spacing;
        width = KEY * 3 + gap * 2;
        height = KEY * 2 + gap + (widget.mouseKeys ? 14 + gap : 0) + (widget.spaceBar ? 8 + gap : 0) + (widget.sneakSprint ? 14 + gap : 0);
    }

    private void items(Minecraft client, Font measure) {
        if (stacks.size() != widget.items.size() || signature == Long.MIN_VALUE) {
            stacks.clear();
            for (String id : widget.items) {
                Item item = HudData.item(id);
                if (item != Items.AIR) stacks.add(new ItemStack(item));
            }
        }
        long next = 17;
        int[] carried = new int[stacks.size()];
        for (int i = 0; i < stacks.size(); i++) {
            carried[i] = client.player == null ? 3 : HudData.count(client.player.getInventory(), stacks.get(i).getItem());
            next = next * 31 + carried[i];
        }
        if (next != signature || counts.size() != carried.length) {
            signature = next;
            counts.clear();
            for (int count : carried) counts.add(Integer.toString(count));
        }
        empty = stacks.isEmpty();
        int n = Math.max(1, stacks.size()), step = SLOT + widget.spacing + 2;
        boolean column = widget.flow == HudProfile.Flow.COLUMN;
        width = (column ? SLOT : n * step - widget.spacing - 2) + pad * 2;
        height = (column ? n * step - widget.spacing - 2 : SLOT) + pad * 2;
    }

    private void armor(Minecraft client, Font measure) {
        stacks.clear();
        labels.clear();
        colours.clear();
        for (EquipmentSlot slot : WORN) {
            ItemStack stack = client.player == null ? sampleArmor(slot) : client.player.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            if (stack.isDamageableItem()) {
                int percent = Math.max(0, (stack.getMaxDamage() - stack.getDamageValue()) * 100 / Math.max(1, stack.getMaxDamage()));
                labels.add(label(measure, percent + "%"));
                colours.add(wear(percent));
            } else {
                labels.add(label(measure, stack.getCount() > 1 ? "x" + stack.getCount() : ""));
                colours.add(-1);
            }
            stacks.add(stack);
        }
        empty = stacks.isEmpty();
        int n = Math.max(1, stacks.size());
        if (widget.flow == HudProfile.Flow.ROW) {
            int step = (widget.labels ? 28 : SLOT) + widget.spacing;
            width = n * step - widget.spacing + pad * 2;
            height = SLOT + (widget.labels ? LINE : 0) + pad * 2;
        } else {
            width = SLOT + (widget.labels ? 30 : 0) + pad * 2;
            height = n * (SLOT + widget.spacing - 1) - widget.spacing + 1 + pad * 2;
        }
    }

    private static ItemStack sampleArmor(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> new ItemStack(Items.DIAMOND_HELMET);
            case CHEST -> new ItemStack(Items.DIAMOND_CHESTPLATE);
            case LEGS -> new ItemStack(Items.DIAMOND_LEGGINGS);
            case FEET -> new ItemStack(Items.DIAMOND_BOOTS);
            case MAINHAND -> new ItemStack(Items.DIAMOND_SWORD);
            default -> new ItemStack(Items.TOTEM_OF_UNDYING);
        };
    }

    /** Green when whole, red when nearly broken. */
    static int wear(int percent) {
        return Mth.hsvToRgb(Math.clamp(percent, 0, 100) / 300f, 0.85f, 1f);
    }

    private void effects(Minecraft client, Font measure, boolean editing) {
        lines.clear();
        sprites.clear();
        labels.clear();
        float widest = 0;
        if (client.player != null) {
            for (MobEffectInstance effect : client.player.getActiveEffects()) {
                if (!effect.showIcon()) continue;
                String name = effect.getEffect().value().getDisplayName().getString();
                if (effect.getAmplifier() > 0) name += " " + roman(effect.getAmplifier() + 1);
                widest = Math.max(widest, add(measure, name, duration(effect), HudEffects.sprite(effect)));
            }
        }
        if (lines.isEmpty() && editing) {
            widest = Math.max(add(measure, "Speed II", "1:23", Identifier.withDefaultNamespace("mob_effect/speed")),
                    add(measure, "Strength", "0:45", Identifier.withDefaultNamespace("mob_effect/strength")));
        }
        empty = lines.isEmpty();
        int n = Math.max(1, lines.size());
        if (widget.flow == HudProfile.Flow.ROW) {
            width = n * (24 + widget.spacing) - widget.spacing + pad * 2;
            height = 18 + (widget.labels ? LINE : 0) + pad * 2;
        } else {
            width = 18 + (widget.labels ? 3 + Math.max(widest, 30) : 0) + pad * 2;
            height = n * (19 + widget.spacing) - widget.spacing - 1 + pad * 2;
        }
    }

    private int add(Font measure, String name, String time, Identifier sprite) {
        Label built = label(measure, name);
        lines.add(built);
        labels.add(label(measure, time));
        sprites.add(sprite);
        return built.width();
    }

    static String duration(MobEffectInstance effect) {
        if (effect.isInfiniteDuration()) return "∞";
        int seconds = effect.getDuration() / 20;
        return seconds >= 3600 ? seconds / 3600 + "h" : seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
    }

    static String roman(int level) {
        String[] numerals = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return level < numerals.length ? numerals[level] : Integer.toString(level);
    }

    private void instrumentLayout(Font measure, HudData data) {
        boolean speed = widget.type == HudProfile.Type.PACE;
        long next = speed ? Math.round(data.speed * 100f) : 31L * data.weather.hashCode() + data.wind.hashCode();
        if (signature != next || lines.size() != 2) {
            lines.clear();
            lines.add(label(measure, speed ? data.text("speed") : data.weather));
            lines.add(label(measure, speed ? "m/s" : data.wind));
            signature = next;
        }
        width = 2 * pad + (speed ? Math.max(60, lines.get(0).width() + lines.get(1).width() + 6)
            : Math.max(54, Math.max(lines.get(0).width(), lines.get(1).width())) + (widget.labels ? 26 : 0));
        height = 2 * pad + (speed ? widget.labels ? 24 : 9 : 20);
    }

    private void compassLayout(Font measure) {
        if (points == null) {
            points = new Label[POINTS.length];
            for (int i = 0; i < POINTS.length; i++) points[i] = label(measure, POINTS[i]);
        }
        width = widget.length;
        height = 22;
    }

    private void target(Font measure, HudData data, boolean editing) {
        empty = data.targetName.isEmpty() && !editing;
        String name = data.targetName.isEmpty() ? "Target" : data.targetName;
        String detail = data.targethp + " HP · " + data.text("targetdist") + " m" + (data.targetpops > 0 ? " · " + data.targetpops + " pops" : "");
        long next = name.hashCode() * 31L + detail.hashCode();
        if (next != signature || lines.size() != 2) {
            signature = next;
            lines.clear();
            lines.add(label(measure, name));
            lines.add(label(measure, detail));
        }
        width = Math.max(110, Math.max(lines.get(0).width(), lines.get(1).width()) + pad * 2);
        height = (widget.healthBar ? 24 : 17) + pad * 2;
    }

    private void alerts(Minecraft client, Font measure, HudData data, boolean editing) {
        lines.clear();
        float widest = 0;
        String[] pieces = {"Helmet", "Chestplate", "Leggings", "Boots"};
        if (data.inWorld && client.player != null) {
            for (int i = 0; i < 4; i++) {
                if (data.durability[i] >= 0 && data.durability[i] < widget.threshold) {
                    widest = warn(measure, pieces[i] + " " + data.durability[i] + "%", widest);
                }
            }
            if (client.player.getHealth() + client.player.getAbsorptionAmount() <= widget.healthThreshold) {
                widest = warn(measure, "LOW HEALTH", widest);
            }
            // Only for someone fighting with totems: carrying one, or having popped one this session.
            if (widget.totemThreshold > 0) {
                int totems = HudData.count(client.player.getInventory(), Items.TOTEM_OF_UNDYING);
                if (totems <= widget.totemThreshold && (totems > 0 || data.mypops > 0)) {
                    widest = warn(measure, totems == 0 ? "NO TOTEMS" : totems == 1 ? "LAST TOTEM" : totems + " TOTEMS", widest);
                }
            }
        }
        if (lines.isEmpty() && editing) widest = warn(measure, "Chestplate 12%", widest);
        empty = lines.isEmpty();
        width = widest + pad * 2;
        height = Math.max(1, lines.size()) * LINE + pad * 2 - 2;
    }

    private float warn(Font measure, String text, float widest) {
        Label line = label(measure, text);
        lines.add(line);
        return Math.max(widest, line.width());
    }

    private void inventory(Minecraft client, Font measure) {
        stacks.clear();
        counts.clear();
        int free = 0;
        if (client.player != null) {
            var items = client.player.getInventory();
            for (int i = 0; i < 36; i++) if (items.getItem(i).isEmpty()) free++;
            for (int i = 9; i < 36; i++) stacks.add(items.getItem(i));
        }
        while (stacks.size() < 27) stacks.add(ItemStack.EMPTY);
        labels.clear();
        labels.add(label(measure, "Free slots: " + free));
        int step = SLOT + widget.spacing;
        width = 9 * step - widget.spacing + pad * 2;
        height = 3 * step - widget.spacing + (widget.labels ? LINE + 1 : 0) + pad * 2;
    }

    /** The sidebar the server shows you: your team's own if it has one, otherwise the shared one. */
    private static Objective sidebar(Minecraft client) {
        if (client.level == null || client.player == null) return null;
        Scoreboard board = client.level.getScoreboard();
        PlayerTeam team = board.getPlayersTeam(client.player.getScoreboardName());
        if (team != null && team.getColor().isPresent()) {
            Objective own = board.getDisplayObjective(team.getColor().get().displaySlot());
            if (own != null) return own;
        }
        return board.getDisplayObjective(DisplaySlot.SIDEBAR);
    }

    private Label label(Font measure, Component text) {
        FormattedCharSequence built = Component.empty().withStyle(font).append(text).getVisualOrderText();
        return new Label(built, measure.width(built));
    }

    /** The title in {@code lines[0]}, then one name per line with its score in {@code labels}, as vanilla orders them. */
    private void scoreboard(Minecraft client, Font measure, boolean editing) {
        lines.clear();
        labels.clear();
        Objective objective = sidebar(client);
        if (objective != null) {
            lines.add(label(measure, objective.getDisplayName()));
            Scoreboard board = objective.getScoreboard();
            var format = objective.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
            board.listPlayerScores(objective).stream().filter(entry -> !entry.isHidden())
                    .sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed()
                            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER))
                    .limit(15).forEach(entry -> {
                        lines.add(label(measure, PlayerTeam.formatNameForTeam(board.getPlayersTeam(entry.owner()), entry.ownerName())));
                        labels.add(label(measure, entry.formatValue(format)));
                    });
        } else if (editing) {
            lines.add(label(measure, "Scoreboard"));
            for (String name : new String[] {"Kills", "Deaths", "Players"}) {
                lines.add(label(measure, name));
                labels.add(label(measure, "12"));
            }
        }
        empty = lines.isEmpty();
        float names = 0, scores = 0;
        for (int i = 1; i < lines.size(); i++) names = Math.max(names, lines.get(i).width());
        for (Label score : labels) scores = Math.max(scores, score.width());
        float body = names + (widget.labels && scores > 0 ? scores + 8 : 0);
        width = Math.max(empty ? 40 : lines.get(0).width(), body) + pad * 2;
        height = Math.max(1, lines.size()) * LINE + pad * 2 - 1;
    }

    // ------------------------------------------------------------------ drawing, at the origin, unscaled

    /** A colour cycling slowly through the hues. */
    private static int rainbow(float offset) {
        float hue = (System.currentTimeMillis() % 9000) / 9000f + offset;
        return Mth.hsvToRgb(hue - (float) Math.floor(hue), 0.6f, 1f);
    }

    static int accent(HudProfile.Theme look) { return look.rainbowAccent ? rainbow(0) : look.accent; }

    private int textX(Label line) {
        return switch (widget.align) {
            case LEFT -> pad;
            case CENTER -> Math.round((width - line.width()) / 2);
            case RIGHT -> Math.round(width - pad - line.width());
        };
    }

    void paint(GuiGraphicsExtractor g, HudProfile.Theme look, Minecraft client) {
        boolean previous = HudRuntime.paintingWidget;
        HudRuntime.paintingWidget = true;
        try {
            paintContents(g, look, client);
        } finally {
            HudRuntime.paintingWidget = previous;
        }
    }

    private void paintContents(GuiGraphicsExtractor g, HudProfile.Theme look, Minecraft client) {
        Font draw = client.font;
        int textColour = 0xFF000000 | (widget.color >= 0 ? widget.color : look.rainbowText ? rainbow(0.5f) : look.text);
        int accentColour = 0xFF000000 | accent(look);
        int secondary = look.labelColor >= 0 ? 0xFF000000 | look.labelColor : accentColour;
        boolean shadow = look.shadow;
        if (widget.background && widget.type != HudProfile.Type.KEYSTROKES) panel(g, look, 0, 0, width, height);
        switch (widget.type) {
            case TEXT -> {
                for (int i = 0; i < lines.size(); i++) g.text(draw, lines.get(i).text(), textX(lines.get(i)), pad + i * LINE, textColour, shadow);
            }
            case KEYSTROKES -> keystrokes(g, look, client, textColour);
            case ITEMS -> {
                boolean column = widget.flow == HudProfile.Flow.COLUMN;
                int step = SLOT + widget.spacing + 2;
                for (int i = 0; i < stacks.size(); i++) {
                    int x = pad + (column ? 0 : i * step), y = pad + (column ? i * step : 0);
                    g.item(stacks.get(i), x, y);
                    if (widget.labels) g.itemDecorations(draw, stacks.get(i), x, y, counts.get(i));
                }
            }
            case ARMOR -> {
                boolean row = widget.flow == HudProfile.Flow.ROW;
                int step = row ? (widget.labels ? 28 : SLOT) + widget.spacing : SLOT + widget.spacing - 1;
                for (int i = 0; i < stacks.size(); i++) {
                    int colour = colours.get(i) >= 0 ? 0xFF000000 | colours.get(i) : textColour;
                    if (row) {
                        int x = pad + i * step, middle = widget.labels ? 6 : 0;
                        g.item(stacks.get(i), x + middle, pad);
                        if (widget.labels) g.text(draw, labels.get(i).text(), x + (28 - labels.get(i).width()) / 2, pad + SLOT + 1, colour, shadow);
                    } else {
                        g.item(stacks.get(i), pad, pad + i * step);
                        if (widget.labels) g.text(draw, labels.get(i).text(), pad + SLOT + 3, pad + 4 + i * step, colour, shadow);
                    }
                }
            }
            case EFFECTS -> {
                boolean row = widget.flow == HudProfile.Flow.ROW;
                for (int i = 0; i < lines.size(); i++) {
                    int x = pad + (row ? i * (24 + widget.spacing) : 0), y = pad + (row ? 0 : i * (19 + widget.spacing));
                    g.blitSprite(RenderPipelines.GUI_TEXTURED, sprites.get(i), row ? x + 3 : x, y, 18, 18);
                    if (!widget.labels) continue;
                    if (row) {
                        g.text(draw, labels.get(i).text(), x + (24 - labels.get(i).width()) / 2, y + 19, secondary, shadow);
                    } else {
                        g.text(draw, lines.get(i).text(), x + 21, y + 1, textColour, shadow);
                        g.text(draw, labels.get(i).text(), x + 21, y + 10, secondary, shadow);
                    }
                }
            }
            case COMPASS -> compass(g, draw, textColour, accentColour, shadow);
            case PACE, WEATHER -> instrument(g, draw, textColour, secondary, shadow);
            case TARGET -> {
                if (lines.size() < 2) return;
                HudData data = HudData.INSTANCE;
                g.text(draw, lines.get(0).text(), textX(lines.get(0)), pad, textColour, shadow);
                if (widget.healthBar) {
                    float share = data.targetmax <= 0 ? 0 : Math.clamp(data.targethp / (float) data.targetmax, 0, 1);
                    Glass.rect(g, pad, pad + 10, width - pad * 2, 4, 2, 0x80000000);
                    if (share > 0) Glass.rect(g, pad, pad + 10, Math.max(4, (width - pad * 2) * share), 4, 2, 0xFF000000 | wear(Math.round(share * 100)));
                }
                g.text(draw, lines.get(1).text(), textX(lines.get(1)), pad + (widget.healthBar ? 16 : 10), textColour, shadow);
            }
            case ALERTS -> {
                // A slow pulse: visible without strobing.
                float pulse = widget.pulse ? 0.65f + 0.35f * (float) Math.sin(System.currentTimeMillis() % 100_000 / 130.0) : 1f;
                int colour = Math.round(255 * pulse) << 24 | widget.alertColor;
                for (int i = 0; i < lines.size(); i++) g.text(draw, lines.get(i).text(), textX(lines.get(i)), pad + i * LINE, colour, shadow);
            }
            case INVENTORY -> {
                int step = SLOT + widget.spacing;
                for (int i = 0; i < stacks.size(); i++) {
                    int x = pad + (i % 9) * step, y = pad + (i / 9) * step;
                    slot(g, look, x, y);
                    if (stacks.get(i).isEmpty()) continue;
                    g.item(stacks.get(i), x, y);
                    g.itemDecorations(draw, stacks.get(i), x, y);
                }
                if (widget.labels && !labels.isEmpty()) g.text(draw, labels.get(0).text(), textX(labels.get(0)), pad + 3 * step + 1, textColour, shadow);
            }
            case SCOREBOARD -> {
                if (lines.isEmpty()) return;
                g.text(draw, lines.get(0).text(), textX(lines.get(0)), pad, secondary, shadow);
                for (int i = 1; i < lines.size(); i++) {
                    int y = pad + i * LINE + 1;
                    g.text(draw, lines.get(i).text(), pad, y, textColour, shadow);
                    if (widget.labels && i - 1 < labels.size()) {
                        Label score = labels.get(i - 1);
                        g.text(draw, score.text(), Math.round(width - pad - score.width()), y, textColour, shadow);
                    }
                }
            }
        }
    }

    private static void slot(GuiGraphicsExtractor g, HudProfile.Theme look, int x, int y) {
        switch (look.surface) {
            case VANILLA -> g.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, x - 1, y - 1, 18, 18,
                    UiSettings.tint(-1, look.vanillaTint, look.opacity));
            case GLASS -> Glass.rect(g, x - 1, y - 1, 18, 18, Math.max(1, look.radius - 2), 0x1CFFFFFF);
            case NONE -> { }
        }
    }

    /** The widget's panel in its look. */
    static void panel(GuiGraphicsExtractor g, HudProfile.Theme look, float x, float y, float w, float h) {
        if (look.surface == HudProfile.Surface.NONE) return;
        if (look.panelShadow > 0) Glass.glow(g, x, y + 2, w, h, 10, Glass.withAlpha(0x000000, Math.round(100 * look.panelShadow)));
        if (look.surface == HudProfile.Surface.VANILLA) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, PANEL_SPRITE, Math.round(x), Math.round(y), Math.round(w), Math.round(h),
                    UiSettings.tint(-1, look.vanillaTint, look.opacity));
            return;
        }
        int alpha = Math.round(look.opacity * 255);
        if (alpha > 0) {
            if (look.gradient > 0 || look.sheen > 0) {
                Glass.gradient(g, x, y, w, h, look.radius, GlassUi.highlight(Glass.withAlpha(look.background, alpha), accent(look), look.sheen),
                        Glass.withAlpha(Glass.lerp(0xFF000000 | look.background, 0xFF000000, look.gradient) & 0xFFFFFF, alpha));
            } else {
                Glass.rect(g, x, y, w, h, look.radius, Glass.withAlpha(look.background, alpha));
            }
        }
        if (look.outline) {
            int top = look.edgeGlow ? Glass.withAlpha(accent(look), 0x90) : Glass.withAlpha(look.outlineColor, 0x38);
            Glass.outline(g, x, y, w, h, look.radius, Glass.fade(top, look.outlineStrength),
                    Glass.fade(Glass.withAlpha(look.outlineColor, 0x12), look.outlineStrength));
            GlassUi.glint(g, x, y, w, look.radius, accent(look), look.sheen * look.outlineStrength);
        }
    }

    /** One key cap: Minecraft's button in the vanilla look, otherwise the panel, filled with the accent while held. */
    private static void cap(GuiGraphicsExtractor g, HudProfile.Theme look, float x, float y, float w, float h, boolean down) {
        if (look.surface == HudProfile.Surface.VANILLA) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, down ? KEY_DOWN_SPRITE : KEY_SPRITE, Math.round(x), Math.round(y),
                    Math.round(w), Math.round(h), UiSettings.tint(-1, look.vanillaTint, look.opacity));
            return;
        }
        if (down) Glass.rect(g, x, y, w, h, look.radius, Glass.withAlpha(accent(look), Math.max(150, Math.round(look.opacity * 255))));
        else panel(g, look, x, y, w, h);
    }

    /** WASD as bound, then the mouse buttons with their clicks per second, the space bar and sneak and sprint. */
    private void keystrokes(GuiGraphicsExtractor g, HudProfile.Theme look, Minecraft client, int textColour) {
        if (keys == null) return;
        var o = client.options;
        int gap = widget.spacing, total = KEY * 3 + gap * 2;
        // Vanilla's button caps are dark, whatever the theme's text colour is.
        int colour = look.surface == HudProfile.Surface.VANILLA && widget.color < 0 ? 0xFFFFFFFF : textColour;
        key(g, look, client.font, KEY + gap, 0, KEY, KEY, keys[0], o.keyUp.isDown(), colour);
        key(g, look, client.font, 0, KEY + gap, KEY, KEY, keys[1], o.keyLeft.isDown(), colour);
        key(g, look, client.font, KEY + gap, KEY + gap, KEY, KEY, keys[2], o.keyDown.isDown(), colour);
        key(g, look, client.font, 2 * (KEY + gap), KEY + gap, KEY, KEY, keys[3], o.keyRight.isDown(), colour);
        int y = 2 * KEY + 2 * gap;
        float half = (total - gap) / 2f;
        if (widget.mouseKeys) {
            key(g, look, client.font, 0, y, half, 14, keys[4], o.keyAttack.isDown(), colour);
            key(g, look, client.font, half + gap, y, half, 14, keys[5], o.keyUse.isDown(), colour);
            y += 14 + gap;
        }
        if (widget.spaceBar) {
            cap(g, look, 0, y, total, 8, o.keyJump.isDown());
            g.fill(total / 2 - 14, y + 3, total / 2 + 14, y + 5, colour);
            y += 8 + gap;
        }
        if (widget.sneakSprint) {
            key(g, look, client.font, 0, y, half, 14, keys[6], o.keyShift.isDown(), colour);
            key(g, look, client.font, half + gap, y, half, 14, keys[7], o.keySprint.isDown(), colour);
        }
    }

    private static void key(GuiGraphicsExtractor g, HudProfile.Theme look, Font font, float x, float y, float w, float h, Label label,
                            boolean down, int colour) {
        cap(g, look, x, y, w, h, down);
        g.text(font, label.text(), Math.round(x + (w - label.width()) / 2), Math.round(y + (h - 7) / 2), colour, look.shadow);
    }

    /** A compact speed history or a player-relative wind indicator. */
    private void instrument(GuiGraphicsExtractor g, Font font, int text, int accent, boolean shadow) {
        if (lines.size() != 2) return;
        HudData data = HudData.INSTANCE;
        if (widget.type == HudProfile.Type.PACE) {
            g.text(font, lines.get(0).text(), pad, pad, text, shadow);
            g.text(font, lines.get(1).text(), Math.round(width) - pad - lines.get(1).width(), pad, accent, shadow);
            if (!widget.labels) return;
            float peak = 6;
            for (int i = 0; i < SpeedHistory.COLUMNS; i++) peak = Math.max(peak, data.pace.at(i));
            float step = (width - 2 * pad) / SpeedHistory.COLUMNS;
            for (int i = 0; i < SpeedHistory.COLUMNS; i++) {
                float h = 1 + data.pace.at(i) * 11 / peak;
                int ink = Glass.fade(accent, 0.28f + 0.72f * (i + 1) / SpeedHistory.COLUMNS);
                Glass.gradient(g, pad + i * step, pad + 24 - h, step - 1, h, 0, ink, Glass.fade(ink, 0.36f));
            }
        } else {
            int x = pad + (widget.labels ? 26 : 0);
            g.text(font, lines.get(0).text(), x, pad + 1, text, shadow);
            g.text(font, lines.get(1).text(), x, pad + 12, accent, shadow);
            if (!widget.labels) return;
            Glass.outline(g, pad, pad, 20, 20, 10, Glass.fade(accent, 0.8f), Glass.fade(accent, 0.3f));
            g.pose().pushMatrix();
            g.pose().translate(pad + 10, pad + 10);
            g.pose().rotate((float) Math.toRadians(data.windYaw - Minecraft.getInstance().gameRenderer.mainCamera().yRot()));
            Glass.rect(g, -0.5f, -5, 1, 11, 0, accent);
            g.pose().translate(0, -6);
            g.pose().rotate(0.7853982f);
            Glass.rect(g, 0, 0, 4, 1, 0, accent);
            Glass.rect(g, 0, 0, 1, 4, 0, accent);
            g.pose().popMatrix();
            Glass.circle(g, pad + 10, pad + 10, 1.5f, text);
        }
    }

    private void compass(GuiGraphicsExtractor g, Font font, int textColour, int accentColour, boolean shadow) {
        if (points == null) return;
        float yaw = Minecraft.getInstance().player == null ? 225 : Minecraft.getInstance().gameRenderer.mainCamera().yRot();
        float centre = width / 2, perDegree = (width - 16) / 180f;
        Glass.gradientPill(g, 6, 16, centre - 6, 1, Glass.fade(accentColour, 0), Glass.fade(accentColour, 0.55f));
        Glass.gradientPill(g, centre, 16, centre - 6, 1, Glass.fade(accentColour, 0.55f), Glass.fade(accentColour, 0));
        for (int mark = 0; mark < 360; mark += width < 130 ? 15 : 5) {
            float offset = Mth.wrapDegrees(mark - yaw);
            if (Math.abs(offset) > 90) continue;
            float x = centre + offset * perDegree;
            float fade = Math.clamp((94 - Math.abs(offset)) / 22, 0, 1);
            if (mark % 45 == 0) {
                Label point = points[mark / 45];
                g.text(font, point.text(), Math.round(x - point.width() / 2f), 5, Glass.fade(mark % 90 == 0 ? textColour : accentColour, fade), shadow);
            }
            float tick = mark % 45 == 0 ? 3 : mark % 15 == 0 ? 2 : 1;
            Glass.rect(g, x - 0.4f, 16 - tick, 0.8f, tick, 0, Glass.fade(textColour, fade * 0.65f));
        }
        Glass.rect(g, centre - 2, 1, 4, 1, 0, accentColour);
        Glass.rect(g, centre - 1, 2, 2, 1, 0, accentColour);
        Glass.circle(g, centre, 16.5f, 1.5f, accentColour);
    }
}
