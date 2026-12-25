package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.pockyl.dhturbo.surface.VirtualLevels;

/**
 * Every try of a patch asks whether its block is air, and vanilla copies the position for that even when there is nothing to
 * add to it. The virtual level only reads the position. C2ME overwrites this method with priority 1100, and only a mixin of
 * a higher priority may inject into it.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.blockpredicates.StateTestingPredicate", priority = 1200)
abstract class StateTestingPredicateMixin {
    @WrapOperation(method = "test(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;offset(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos dhturbo$noCopy(BlockPos pos, Vec3i offset, Operation<BlockPos> original, @Local(argsOnly = true) LevelAccessor level) {
        return offset == Vec3i.ZERO && VirtualLevels.is(level) ? pos : original.call(pos, offset);
    }
}
