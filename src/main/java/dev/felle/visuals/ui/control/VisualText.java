package dev.felle.visuals.ui.control;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

/** Labels hardly ever change, so their right-to-left shaping is kept instead of being worked out every frame. */
final class VisualText {
    static final int LIMIT = 512;
    private static final Map<String, FormattedCharSequence> SHAPED = new LinkedHashMap<>(LIMIT, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, FormattedCharSequence> oldest) { return size() > LIMIT; }
    };
    private static Language language;
    private static boolean rightToLeft;

    private VisualText() {}

    /** Render thread only. */
    static FormattedCharSequence of(String value) {
        Language current = Language.getInstance();
        if (current != language || current.isDefaultRightToLeft() != rightToLeft) {
            SHAPED.clear();
            language = current;
            rightToLeft = current.isDefaultRightToLeft();
        }
        FormattedCharSequence shaped = SHAPED.get(value);
        if (shaped == null) SHAPED.put(value, shaped = current.getVisualOrder(FormattedText.of(value)));
        return shaped;
    }
}
