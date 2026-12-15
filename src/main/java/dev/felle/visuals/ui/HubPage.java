package dev.felle.visuals.ui;

import dev.felle.visuals.ui.control.GlassControl;
import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;

/**
 * One module page of the hub: header, optional master switch, a live status line and grouped settings.
 * {@code master} may be null (no switch); {@code sections} is empty for the home page.
 */
public record HubPage(String id, String title, String subtitle, Identifier icon, int accent,
                      GlassControl master, Supplier<String> status, List<Section> sections) {

    /** A card needs its switch and preview immediately, but the settings belong to its own screen. */
    HubPage(String id, String title, String subtitle, Identifier icon, int accent,
            GlassControl master, Supplier<String> status, Supplier<List<Section>> build) {
        this(id, title, subtitle, icon, accent, master, status, new DeferredSections(build));
    }

    // Access stays on the client thread. Reuse the exact rows for search jumps, fields and drags.
    private static final class DeferredSections extends AbstractList<Section> {
        private Supplier<List<Section>> build;
        private List<Section> value;

        DeferredSections(Supplier<List<Section>> build) { this.build = build; }

        List<Section> resolve() {
            if (value == null) {
                value = List.copyOf(build.get());
                build = null;
            }
            return value;
        }

        @Override public Section get(int index) { return resolve().get(index); }
        @Override public int size() { return resolve().size(); }
        @Override public Iterator<Section> iterator() { return resolve().iterator(); }
    }

    void prepareSections() {
        if (sections instanceof DeferredSections pending) pending.resolve();
    }

    boolean sectionsReady() {
        return !(sections instanceof DeferredSections pending) || pending.value != null;
    }

    /**
     * A group of settings. With a {@code toggle} the group has its own switch: off, its rows fold away and only
     * the switch remains. Any group can also be folded by clicking its title.
     */
    public record Section(String title, GlassControl toggle, BooleanSupplier enabled, List<Row> rows) {
        public Section(String title, List<Row> rows) { this(title, null, () -> true, rows); }
        public Section(String title, Row... rows) { this(title, null, () -> true, List.of(rows)); }

        /** A group with its own on/off switch. */
        public static Section switched(String title, BooleanSupplier get, java.util.function.Consumer<Boolean> set, Row... rows) {
            return new Section(title, new dev.felle.visuals.ui.control.ToggleControl(get, set), get, List.of(rows));
        }
    }

    /** {@code hint} is shown in the hint bar while the row is hovered. */
    public record Row(String label, String hint, GlassControl control, BooleanSupplier visible) {
        public Row(String label, String hint, GlassControl control) { this(label, hint, control, () -> true); }
    }
}
