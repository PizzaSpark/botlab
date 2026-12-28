package dev.botlab.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.botlab.loader.BotLabLoader;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells scripts which keys the player presses. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
	@Inject(method = "keyPress", at = @At("HEAD"))
	private void botlab$key(long window, int action, KeyEvent event, CallbackInfo ci) {
		if (action == InputConstants.PRESS) BotLabLoader.onKey(event.key());
	}
}
