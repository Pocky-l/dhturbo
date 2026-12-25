package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;

import com.pockyl.dhturbo.surface.VirtualLevels;

/**
 * A feature that throws on the virtual level is caught inside its own placement, not by whoever called it: mods that
 * wrap the call (Structure Essentials logs every failure, millions of lines over a horizon) never see it, and a patch
 * whose flower fails goes on with its other tries. Such placements also run without vanilla's streams
 * ({@code Placements}). Real levels pass straight through.
 */
@Mixin(PlacedFeature.class)
public abstract class PlacedFeatureMixin {
    @WrapMethod(method = "placeWithContext")
    private boolean dhturbo$catchOnVirtualLevel(PlacementContext context, RandomSource random, BlockPos pos,
                                                 Operation<Boolean> original) {
        if (!VirtualLevels.is(context.getLevel())) {
            return original.call(context, random, pos);
        }
        return VirtualLevels.placeFeature(context.getLevel(), (PlacedFeature) (Object) this, context, random, pos);
    }
}
