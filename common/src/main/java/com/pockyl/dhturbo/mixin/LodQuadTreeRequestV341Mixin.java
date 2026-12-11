package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.dh.HorizonFill;

/**
 * {@link LodQuadTreeRequestMixin} for DH 3.4.1 and later, where the check became an instance method (GH #11).
 */
@Mixin(value = LodQuadTree.class, remap = false)
abstract class LodQuadTreeRequestV341Mixin {
    @Inject(method = "threadPoolCanAcceptWorldGenTasks", at = @At("HEAD"), cancellable = true)
    private void dhturbo$keepRequesting(CallbackInfoReturnable<Boolean> callback) {
        if (HorizonFill.filling()) {
            callback.setReturnValue(true);
        }
    }
}
