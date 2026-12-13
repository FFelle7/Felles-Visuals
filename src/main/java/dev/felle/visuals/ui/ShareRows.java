package dev.felle.visuals.ui;

import dev.felle.visuals.share.ChatShare;
import dev.felle.visuals.share.SharedLook;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;

/** The "Share in chat" section at the end of each module whose look can be shared. */
final class ShareRows {
    private ShareRows() {}

    static Section section(SharedLook... looks) {
        Row[] rows = new Row[looks.length];
        for (int i = 0; i < looks.length; i++) {
            SharedLook look = looks[i];
            rows[i] = new Row(looks.length == 1 ? "Share in chat" : "Share " + look.title,
                "Post your " + look.title + " settings in chat. Players with FellesVisuals get an Apply link.",
                new ButtonControl("Share in chat", false, () -> ChatShare.share(look)));
        }
        return new Section("Share", rows);
    }
}
