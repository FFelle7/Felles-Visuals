package dev.felle.visuals.menu;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

/** Draws the menu wordmark while the game loads, and gives the vanilla title screen a way back to ours. */
public final class MenuHooks {
    private MenuHooks() {}

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> MenuBackground.prepare());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> CustomMenuBackground.close());
        ClientTickEvents.END_CLIENT_TICK.register(client -> CustomMenuBackground.tick());
        if (MenuSettings.onLunar()) return;
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen.getClass() != TitleScreen.class) return;
            Screens.getWidgets(screen).add(Button.builder(Component.literal("Felle's menu"), button -> {
                MenuSettings.get().customMenu = true;
                MenuSettings.save();
                client.gui.setScreen(new FellesTitleScreen());
            }).bounds(4, 4, 84, 20).build());
        });
    }
}
