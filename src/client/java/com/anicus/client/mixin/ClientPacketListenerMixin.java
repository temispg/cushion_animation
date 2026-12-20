package com.anicus.client.mixin;

import com.anicus.client.CussionAnimationClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleMovePlayer", at = @At("HEAD"))
	private void cussionAnimation$beforePlayerPositionPacket(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isSameThread() && mc.player != null) {
			CussionAnimationClient.getController().onPrePlayerPositionPacket(mc.player);
		}
	}
}
