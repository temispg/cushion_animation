package com.anicus.client.mixin;

import com.anicus.client.CussionAnimationClient;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	private Level level;

	@Shadow
	private Entity entity;

	@Shadow
	private Vec3 position;

	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "update", at = @At("HEAD"))
	private void cussionAnimation$beginFrame(DeltaTracker deltaTracker, CallbackInfo ci) {
		CussionAnimationClient.getController().beginFrame(deltaTracker, this.minecraft.isPaused());
	}

	@Inject(
			method = "alignWithEntity",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/Camera;setPosition(DDD)V",
					shift = At.Shift.AFTER
			)
	)
	private void cussionAnimation$applyCushionOffset(float partialTick, CallbackInfo ci) {
		Vec3 adjusted = CussionAnimationClient.getController().applyCameraOffset(
				this.level,
				this.entity,
				this.position,
				this.minecraft.options.getCameraType()
		);
		if (adjusted != null) {
			this.setPosition(adjusted);
		}
	}

	@Inject(method = "reset", at = @At("HEAD"))
	private void cussionAnimation$onReset(CallbackInfo ci) {
		CussionAnimationClient.getController().reset();
	}
}
