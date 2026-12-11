package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.dh.HorizonFill;

/**
 * While the horizon fills, requests go on although the loaders are busy building the sections the tree just made.
 * DH up to 3.4.0, where the check is static; {@link LodQuadTreeRequestV341Mixin} covers 3.4.1 and later.
 */
@Mixin(value = LodQuadTree.class, remap = false)
abstract class LodQuadTreeRequestMixin {
    @Inject(method = "threadPoolCanAcceptWorldGenTasks", at = @At("HEAD"), cancellable = true)
    private static void dhturbo$keepRequesting(CallbackInfoReturnable<Boolean> callback) {
        if (HorizonFill.filling()) {
            callback.setReturnValue(true);
        }
    }
}
