package com.pockyl.dhturbo.mixin;

import com.pockyl.dhturbo.dh.HorizonFill;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * On entering a world and after a teleport Distant Horizons loads and builds hundreds of sections with all its threads, while
 * the game loads its own chunks: every core was busy and the mouse felt heavy. Some of its threads wait until the rush is
 * over; the player's setting stays as it is.
 */
@Mixin(targets = "com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker", remap = false)
abstract class PriorityTaskPickerMixin {
    @Redirect(method = "startNextTask", at = @At(value = "INVOKE", target = "Ljava/lang/Integer;intValue()I"))
    private int dhturbo$leaveCores(Integer threads) {
        return HorizonFill.dhThreads(threads);
    }
}
