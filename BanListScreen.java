package de.serverbanmarker;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;
import java.util.Map;

/** Uebersicht: auf welchen Servern ist der aktuelle Account gebannt - und wie lange noch. */
public class BanListScreen extends Screen {
	private static final int ROW_H = 36;
	private static final int GAP = 4;

	private final Screen parent;
	private double scroll = 0;

	public BanListScreen(Screen parent) {
		super(Text.literal("Banns"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Fertig"), b -> this.close())
				.dimensions(cx - 105, this.height - 28, 100, 20).build());
		this.addDrawableChild(ButtonWidget.builder(Text.literal("Alle l\u00f6schen"), b -> {
			BanTracker.clearCurrent();
			this.scroll = 0;
		}).dimensions(cx + 5, this.height - 28, 100, 20).build());
	}

	@Override
	public void close() {
		this.client.setScreen(this.parent);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		this.scroll -= verticalAmount * 14;
		return true;
	}

	@Override
	public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
		super.render(ctx, mouseX, mouseY, delta);

		ctx.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal("Gebannt auf Servern").formatted(Formatting.RED, Formatting.BOLD),
				this.width / 2, 8, 0xFFFFFFFF);
		ctx.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal("Account: " + BanTracker.currentAccountName()).formatted(Formatting.GRAY),
				this.width / 2, 20, 0xFFAAAAAA);

		int top = 36;
		int bottom = this.height - 36;
		int w = Math.min(this.width - 20, 340);
		int left = this.width / 2 - w / 2;
		int right = left + w;

		List<Map.Entry<String, BanTracker.BanRecord>> entries = BanTracker.list();

		if (entries.isEmpty()) {
			ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Keine Banns gespeichert."),
					this.width / 2, this.height / 2 - 10, 0xFFFFFFFF);
			ctx.drawCenteredTextWithShadow(this.textRenderer,
					Text.literal("Klick in der Serverliste auf einen Server, dann wird ein Bann erkannt.")
							.formatted(Formatting.GRAY),
					this.width / 2, this.height / 2 + 4, 0xFFAAAAAA);
			return;
		}

		int contentH = entries.size() * (ROW_H + GAP);
		double maxScroll = Math.max(0, contentH - (bottom - top));
		this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));

		ctx.enableScissor(left, top, right, bottom);
		for (int i = 0; i < entries.size(); i++) {
			int y = top + i * (ROW_H + GAP) - (int) this.scroll;
			if (y + ROW_H < top || y > bottom) continue;

			Map.Entry<String, BanTracker.BanRecord> e = entries.get(i);
			BanTracker.BanRecord r = e.getValue();
			String address = e.getKey();
			String name = r.serverName != null && !r.serverName.isBlank() ? r.serverName : address;

			ctx.fill(left, y, right, y + ROW_H, 0x66CC0000);
			ctx.fill(left, y, left + 2, y + ROW_H, 0xFFFF3030);

			// Zeile 1: Name (links), Restdauer (rechts)
			ctx.drawTextWithShadow(this.textRenderer,
					Text.literal(Formatting.strip(name)).formatted(Formatting.RED, Formatting.BOLD),
					left + 8, y + 4, 0xFFFF5555);
			Text remaining = Text.literal((r.ipBan ? "IP-Bann: " : "") + BanTracker.remainingText(r))
					.formatted(Formatting.WHITE);
			ctx.drawTextWithShadow(this.textRenderer, remaining,
					right - 6 - this.textRenderer.getWidth(remaining), y + 4, 0xFFFFFFFF);

			// Zeile 2: Adresse
			ctx.drawTextWithShadow(this.textRenderer, Text.literal(address).formatted(Formatting.GRAY),
					left + 8, y + 15, 0xFFAAAAAA);

			// Zeile 3: Ablaufdatum + Grund
			String until = BanTracker.untilText(r);
			String reason = r.reason != null ? r.reason.replace('\n', ' ').trim() : "";
			String line3 = until;
			if (!reason.isEmpty()) line3 = (line3.isEmpty() ? "Grund: " : line3 + " | ") + reason;
			if (!line3.isEmpty()) {
				line3 = this.textRenderer.trimToWidth(line3, w - 16);
				ctx.drawTextWithShadow(this.textRenderer, Text.literal(line3).formatted(Formatting.RED),
						left + 8, y + 25, 0xFFFF8080);
			}
		}
		ctx.disableScissor();
	}
}
