package dev.botlab.mixin;

import dev.botlab.loader.BotLabLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells scripts about blocks that change. Newly loaded chunks don't count. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "setBlocksDirty", at = @At("HEAD"))
	private void botlab$blockChanged(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
		BotLabLoader.onBlockChange(pos, before, after);
	}
}
