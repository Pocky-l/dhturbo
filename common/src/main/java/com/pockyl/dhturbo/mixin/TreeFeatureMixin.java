package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import org.spongepowered.asm.mixin.Mixin;

import com.pockyl.dhturbo.surface.VirtualLevels;

import java.util.Set;

/**
 * Trees grown for the horizon skip the distances between leaves and logs, which nobody sees but which took half of the
 * time a forest needs. The tree is complete by then and no random is used, so the next one grows as in the real world.
 */
@Mixin(TreeFeature.class)
public abstract class TreeFeatureMixin {
    @WrapMethod(method = "updateLeaves")
    private static DiscreteVoxelShape dhturbo$skipDistances(LevelAccessor level, BoundingBox box, Set<BlockPos> logs,
                                                            Set<BlockPos> decorations, Set<BlockPos> roots,
                                                            Operation<DiscreteVoxelShape> original) {
        return VirtualLevels.is(level) ? VirtualLevels.settleTree(level, box, logs, decorations, roots)
                : original.call(level, box, logs, decorations, roots);
    }
}
