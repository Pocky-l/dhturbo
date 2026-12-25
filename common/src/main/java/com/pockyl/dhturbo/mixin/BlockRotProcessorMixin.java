package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.pockyl.dhturbo.surface.VirtualLevels;

/**
 * Ruins make a new random for every block of their template, only to draw one number. On a virtual level one random per
 * thread is seeded anew instead: the numbers are the same.
 */
@Mixin(BlockRotProcessor.class)
public abstract class BlockRotProcessorMixin {
    @WrapOperation(method = "processBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;getRandom(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/util/RandomSource;"))
    private RandomSource dhturbo$reuse(StructurePlaceSettings settings, BlockPos pos, Operation<RandomSource> original,
                                       @Local(argsOnly = true) LevelReader level) {
        return pos != null && VirtualLevels.is(level) && ((StructurePlaceSettingsAccessor) settings).dhturbo$random() == null
                ? VirtualLevels.randomAt(pos) : original.call(settings, pos);
    }
}
