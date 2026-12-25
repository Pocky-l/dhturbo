package com.pockyl.dhturbo.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Asks a placement filter directly, without the stream of one position around its answer. */
@Mixin(PlacementFilter.class)
public interface PlacementFilterInvoker {
    @Invoker("shouldPlace")
    boolean dhturbo$shouldPlace(PlacementContext context, RandomSource random, BlockPos pos);
}
