package dev.felle.visuals.ui;

import dev.felle.visuals.FellesVisualsClient;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Searchable registry-backed picker. Icons use Minecraft's active item models/resource packs. */
public final class ArenaBlockPickerScreen extends Screen {
    public record Entry(String id, String name, ItemStack icon) {}
    private record Cell(Entry entry, Button button) {}
    private final Screen parent;
    private final java.util.function.Predicate<String> selected;
    private final java.util.function.Consumer<String> choose;
    private final Runnable close;
    private final boolean arena;
    private final List<Entry> entries;
    private final List<Cell> cells = new ArrayList<>();
    private List<Entry> filtered = List.of();
    private EditBox search;
    private Button previous, next;
    private String query = "";
    private int page, columns, rows, left, top, panelWidth, panelHeight, gridX, gridY;
    private static final int CELL_WIDTH = 34, CELL_HEIGHT = 26;

    public ArenaBlockPickerScreen(Screen parent) {
        this(parent, "Custom Ground blocks", blocks(),
            id -> FellesVisualsClient.settings().arenaBlocks.contains(id), id -> {
                var s = FellesVisualsClient.settings();
                s.arenaAllBlocks = false;
                if (!s.arenaBlocks.remove(id)) s.arenaBlocks.add(id);
            }, FellesVisualsClient::saveSettings, true);
        FellesVisualsClient.settings().normalize();
    }

    public ArenaBlockPickerScreen(Screen parent, String title, List<Entry> entries,
            java.util.function.Predicate<String> selected, java.util.function.Consumer<String> choose, Runnable close) {
        this(parent, title, entries, selected, choose, close, false);
    }

    private ArenaBlockPickerScreen(Screen parent, String title, List<Entry> entries,
            java.util.function.Predicate<String> selected, java.util.function.Consumer<String> choose, Runnable close, boolean arena) {
        super(Component.literal(title)); this.parent = parent; this.entries = entries;
        this.selected = selected; this.choose = choose; this.close = close; this.arena = arena;
    }

    public static List<Entry> blocks() {
        return BuiltInRegistries.BLOCK.stream().filter(block -> !block.defaultBlockState().isAir())
            .map(block -> new Entry(BuiltInRegistries.BLOCK.getKey(block).toString(), block.getName().getString(), new ItemStack(block.asItem())))
            .sorted(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id)).toList();
    }

    public static List<Entry> items() {
        return BuiltInRegistries.ITEM.stream().filter(item -> item != net.minecraft.world.item.Items.AIR)
            .map(item -> { var stack = new ItemStack(item); return new Entry(BuiltInRegistries.ITEM.getKey(item).toString(), stack.getHoverName().getString(), stack); })
            .sorted(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id)).toList();
    }

    @Override protected void init() {
        cells.clear();
        columns = Math.max(1, Math.min(8, (width - 40) / CELL_WIDTH));
        rows = Math.max(1, Math.min(5, (height - 126) / CELL_HEIGHT));
        panelWidth = Math.max(228, columns * CELL_WIDTH + 24);
        panelHeight = rows * CELL_HEIGHT + 110;
        left = (width - panelWidth) / 2;
        top = Math.max(2, (height - panelHeight) / 2);
        gridX = (width - columns * CELL_WIDTH) / 2;
        gridY = top + 56;
        search = new EditBox(font, left + 12, top + 28, panelWidth - 24, 20,
            Component.literal("Search entries"));
        search.setMaxLength(128);
        search.setHint(Component.literal("Search name or registry ID..."));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            page = 0;
            filter();
        });
        addRenderableWidget(search);
        int footer = top + panelHeight - 26;
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> { page--; populate(); })
            .bounds(left + 12, footer, 24, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> { page++; populate(); })
            .bounds(left + 40, footer, 24, 20).build());
        if (arena) addRenderableWidget(Button.builder(Component.literal("Every solid floor"), button -> {
            FellesVisualsClient.settings().arenaAllBlocks = !FellesVisualsClient.settings().arenaAllBlocks;
        }).bounds(left + panelWidth - 194, footer, 124, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
            .bounds(left + panelWidth - 66, footer, 54, 20).build());
        filter();
        setInitialFocus(search);
    }

    private void filter() {
        String term = query.strip().toLowerCase(Locale.ROOT);
        filtered = entries.stream().filter(entry -> entry.id().contains(term)
            || entry.name().toLowerCase(Locale.ROOT).contains(term)).toList();
        populate();
    }

    private int pages() { return Math.max(1, (filtered.size() + columns * rows - 1) / (columns * rows)); }

    private void populate() {
        for (Cell cell : cells) removeWidget(cell.button());
        cells.clear();
        page = Math.clamp(page, 0, pages() - 1);
        int first = page * columns * rows;
        for (int i = 0; i < columns * rows && first + i < filtered.size(); i++) {
            Entry entry = filtered.get(first + i);
            int x = gridX + (i % columns) * CELL_WIDTH;
            int y = gridY + (i / columns) * CELL_HEIGHT;
            Button button = addRenderableWidget(Button.builder(Component.literal(entry.icon().isEmpty() ? "?" : ""),
                clicked -> choose(entry.id()))
                .bounds(x, y, CELL_WIDTH - 2, CELL_HEIGHT - 2)
                .tooltip(Tooltip.create(Component.literal(entry.name() + "\n" + entry.id()))).build());
            cells.add(new Cell(entry, button));
        }
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    private void choose(String id) { choose.accept(id); }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0x8A080808);
        graphics.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xAA252628, 0xAA0E0F10);
        graphics.fill(left, top, left + panelWidth, top + 2, 0xFFB8C4D2);
        graphics.centeredText(font, title, width / 2, top + 11, 0xFFF4F4F5);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        
        Entry hovered = null;
        for (Cell cell : cells) {
            Button button = cell.button();
            if (selected.test(cell.entry().id()))
                graphics.outline(button.getX(), button.getY(), button.getWidth(), button.getHeight(), 0xFF90E8D0);
            if (!cell.entry().icon().isEmpty()) graphics.item(cell.entry().icon(), button.getX() + 8, button.getY() + 4);
            if (button.isMouseOver(mouseX, mouseY)) hovered = cell.entry();
        }
        int infoY = gridY + rows * CELL_HEIGHT + 2;
        String info = hovered == null ? arena ? (FellesVisualsClient.settings().arenaAllBlocks ? "Every solid floor selected" : FellesVisualsClient.settings().arenaBlocks.size() + " block types selected") : "Choose a target" : hovered.name();
        graphics.text(font, font.plainSubstrByWidth(info, panelWidth - 24), left + 12, infoY, 0xFFD8D9DB, false);
        String detail = hovered == null ? filtered.size() + " entries | Page " + (page + 1) + "/" + pages()
            : hovered.id();
        graphics.text(font, font.plainSubstrByWidth(detail, panelWidth - 24), left + 12, infoY + 11, 0xFF9EA0A4, false);
    }

    @Override public void onClose() {
        close.run();
        minecraft.gui.setScreen(parent);
    }

    @Override public boolean isPauseScreen() { return false; }
}
