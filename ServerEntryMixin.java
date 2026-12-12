package de.serverbanmarker.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import de.serverbanmarker.BanTracker;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerServerListWidget;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiplayerServerListWidget.ServerEntry.class)
public abstract class ServerEntryMixin {
	@Shadow @Final private ServerInfo server;

	/** Transparenter roter Hintergrund hinter gebannten Servern. */
	@Inject(method = "render", at = @At("HEAD"))
	private void serverbanmarker$background(DrawContext context, int mouseX, int mouseY, boolean hovered,
											float deltaTicks, CallbackInfo ci) {
		if (BanTracker.get(this.server.address) == null) return;
		MultiplayerServerListWidget.ServerEntry self = (MultiplayerServerListWidget.ServerEntry) (Object) this;
		int x = self.getContentX();
		int y = self.getContentY();
		int w = self.getContentWidth();
		int h = self.getContentHeight();
		context.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0x66CC0000);
		context.fill(x - 1, y - 1, x + 1, y + h + 1, 0xFFFF3030);
	}

	/** Servername: fett + rot, wenn gebannt. Nur LESEN des Feldes (GETFIELD). */
	@ModifyExpressionValue(method = "render",
			at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
					target = "Lnet/minecraft/client/network/ServerInfo;name:Ljava/lang/String;"))
	private String serverbanmarker$name(String original) {
		BanTracker.BanRecord r = BanTracker.get(this.server.address);
		if (r == null || original == null) return original;
		return "\u00a7c\u00a7l" + Formatting.strip(original) + "\u00a7r";
	}

	/** MOTD-Bereich: zeigt Bann-Status und Restdauer. Nur LESEN des Feldes (GETFIELD). */
	@ModifyExpressionValue(method = "render",
			at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
					target = "Lnet/minecraft/client/network/ServerInfo;label:Lnet/minecraft/text/Text;"))
	private Text serverbanmarker$label(Text original) {
		BanTracker.BanRecord r = BanTracker.get(this.server.address);
		if (r == null) return original;
		return Text.literal(BanTracker.describe(r)).formatted(Formatting.RED);
	}
}
