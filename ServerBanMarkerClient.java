package de.serverbanmarker;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public class ServerBanMarkerClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		BanTracker.load();

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ServerInfo info = handler.getServerInfo();
			if (info != null) {
				BanTracker.onJoined(info.address, info.name);
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> BanTracker.onLeftServer());

		// Erst wenn du ein paar Sekunden wirklich auf dem Server bleibst, gilt der Bann als aufgehoben.
		ClientTickEvents.END_CLIENT_TICK.register(client -> BanTracker.tick());

		// "Ban"-Button oben links im Hauptmenue (und in der Serverliste)
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof TitleScreen || screen instanceof MultiplayerScreen) {
				int count = BanTracker.list().size();
				Text label = Text.literal(count > 0 ? "Ban (" + count + ")" : "Ban")
						.formatted(Formatting.RED, Formatting.BOLD);
				Screens.getButtons(screen).add(
						ButtonWidget.builder(label, b -> client.setScreen(new BanListScreen(screen)))
								.dimensions(4, 4, 60, 20).build());
			}
		});
	}
}
