package com.pockyl.dhturbo.mixin;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.client.NearGround;
import com.seibel.distanthorizons.core.util.RenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps distant terrain under the player's feet until the game's chunks are there, see {@link NearGround}. */
@Mixin(value = RenderUtil.class, remap = false)
abstract class RenderUtilMixin {
    @Unique
    private static volatile boolean dhturbo$broken;

    @Inject(method = "getNearClipPlaneInBlocks", at = @At("RETURN"), cancellable = true)
    private static void dhturbo$untilChunksCome(CallbackInfoReturnable<Float> callback) {
        if (dhturbo$broken) {
            return;
        }
        try {
            float wanted = callback.getReturnValueF();
            float distance = NearGround.distance(wanted);
            if (distance < wanted) {
                callback.setReturnValue(distance);
            }
        } catch (Throwable e) {
            dhturbo$broken = true;
            DhTurbo.LOGGER.error("DH Turbo's near terrain hook failed and is switched off", e);
        }
    }
}
