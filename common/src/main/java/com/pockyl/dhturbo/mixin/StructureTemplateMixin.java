package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.pockyl.dhturbo.surface.StructureBoxes;
import com.pockyl.dhturbo.surface.VirtualLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Templates of distant structures go through their processors with the chunk's blocks only (see {@link StructureBoxes}). */
@Mixin(StructureTemplate.class)
public abstract class StructureTemplateMixin {
    @ModifyExpressionValue(method = "placeInWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$Palette;blocks()Ljava/util/List;"))
    private List<StructureTemplate.StructureBlockInfo> dhturbo$blocksInChunk(
            List<StructureTemplate.StructureBlockInfo> blocks, @Local(argsOnly = true) ServerLevelAccessor level,
            @Local(argsOnly = true, ordinal = 0) BlockPos offset, @Local(argsOnly = true) StructurePlaceSettings settings) {
        return VirtualLevels.is(level) ? StructureBoxes.inChunk(blocks, offset, settings) : blocks;
    }
}
