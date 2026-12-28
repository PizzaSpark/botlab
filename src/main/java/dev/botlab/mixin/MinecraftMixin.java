package dev.botlab.mixin;

import dev.botlab.loader.BotLabLoader;
import dev.botlab.loader.PlayerActions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every hook BotLab needs inside Minecraft. Keep it small: changing this file needs a game restart. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin implements PlayerActions {
	@Shadow
	private boolean startAttack() {
		throw new AssertionError();
	}

	@Shadow
	private void startUseItem() {
		throw new AssertionError();
	}

	@Override
	public void botlab$attack() {
		startAttack();
	}

	@Override
	public void botlab$use() {
		startUseItem();
	}

	/** Once per drawn frame, just before Minecraft applies the player's own mouse movement. */
	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V"))
	private void botlab$frame(boolean advanceGameTime, CallbackInfo ci) {
		BotLabLoader.INSTANCE.onFrame();
	}

	/** Lets a bot hold the attack key while the game window isn't focused. */
	@Redirect(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z"))
	private boolean botlab$grabbed(MouseHandler mouse) {
		return mouse.isMouseGrabbed() || BotLabLoader.INSTANCE.getBotRunning();
	}
}
