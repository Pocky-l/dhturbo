package com.pockyl.dhturbo.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.RepeatingPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Asks a repeating modifier for its count, without the stream of positions it makes of it. */
@Mixin(RepeatingPlacement.class)
public interface RepeatingPlacementInvoker {
    @Invoker("count")
    int dhturbo$count(RandomSource random, BlockPos pos);
}
