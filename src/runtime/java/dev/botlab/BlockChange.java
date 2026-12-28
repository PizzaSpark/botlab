package dev.botlab;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** A block that turned into another one. */
public record BlockChange(BlockPos pos, BlockState before, BlockState after) {
}
