package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.pockyl.dhturbo.surface.VirtualLevels;

/**
 * Block predicates of height ranges ask a world generation level for its server level, only to learn the heights of the world. A
 * virtual level has none and the feature was given up; it knows its heights itself, as the levels that generate nothing do.
 */
@Mixin(WorldGenerationContext.class)
public abstract class WorldGenerationContextMixin {
    @WrapOperation(method = "of", at = @At(value = "CONSTANT", args = "classValue=net/minecraft/world/level/WorldGenLevel", ordinal = 0))
    private static boolean dhturbo$heightsOfVirtualLevel(Object level, Operation<Boolean> original) {
        return !VirtualLevels.is(level) && original.call(level);
    }
}
