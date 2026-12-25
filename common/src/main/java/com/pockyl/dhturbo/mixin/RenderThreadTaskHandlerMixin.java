package com.pockyl.dhturbo.mixin;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.FillReport;
import com.pockyl.dhturbo.dh.HorizonFill;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons uploads finished sections on the render thread and takes half a frame for it, once per pass that draws
 * distant terrain: with a shader pack's shadows that is the whole frame. While a view fills there is always something to
 * upload, so every frame came late and the mouse felt heavy.
 */
@Mixin(targets = "com.seibel.distanthorizons.core.render.RenderThreadTaskHandler", remap = false)
abstract class RenderThreadTaskHandlerMixin {
    @ModifyVariable(method = "runRenderThreadTasks(J)V", at = @At("HEAD"), argsOnly = true)
    private long dhturbo$leaveTimeForTheFrame(long nanos) {
        if (DhTurbo.DEBUG) {
            FillReport.uploadsBegin();
        }
        return HorizonFill.uploadNanos(nanos);
    }

    @Inject(method = "runRenderThreadTasks(J)V", at = @At("RETURN"))
    private void dhturbo$measure(CallbackInfo callback) {
        if (DhTurbo.DEBUG) {
            FillReport.uploadsEnd();
        }
    }
}
