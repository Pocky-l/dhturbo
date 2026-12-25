package com.pockyl.dhturbo.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Distant Horizons reserves 7.7 MB of lists for every thread that lights chunks and never frees them: 92 MB while a view
 * loads. The lists grow on their own, so they start small.
 */
@Mixin(targets = "com.seibel.distanthorizons.core.generation.DhLightingEngine$StableLightPosStack", remap = false)
abstract class StableLightPosStackMixin {
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 120000))
    private int dhturbo$startSmall(int size) {
        return 3 * 1024;
    }
}
