package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.feature.treedecorators.BeehiveDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.pockyl.dhturbo.surface.VirtualLevels;

import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Vanilla picks the side of the tree a bee nest hangs on without the world's random, so a distant tree had its nest somewhere
 * else every time it was built, and two tiles sharing a tree did not agree. There the place depends on the tree alone.
 */
@Mixin(BeehiveDecorator.class)
public abstract class BeehiveDecoratorMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE", target = "Ljava/util/Collections;shuffle(Ljava/util/List;)V"))
    private void dhturbo$sameEveryTime(List<BlockPos> places, Operation<Void> original, @Local(argsOnly = true) TreeDecorator.Context context) {
        if (places.isEmpty() || !VirtualLevels.is(context.level())) {
            original.call(places);
            return;
        }
        Collections.shuffle(places, new Random(places.get(0).asLong()));
    }
}
