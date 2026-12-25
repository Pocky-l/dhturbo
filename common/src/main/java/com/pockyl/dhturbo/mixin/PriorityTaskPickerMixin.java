package com.pockyl.dhturbo.mixin;

import com.pockyl.dhturbo.dh.HorizonFill;
import com.seibel.distanthorizons.core.render.RenderThreadTaskHandler;
import com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker;
import java.util.concurrent.TimeUnit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * On entering a world and after a teleport Distant Horizons loads and builds hundreds of sections with all its threads, while
 * the game loads its own chunks: every core was busy and the mouse felt heavy. Some of its threads wait until the rush is
 * over; the player's setting stays as it is.
 *
 * <p>On leaving a world the render thread waits up to five seconds for these threads, while they wait for the render thread to
 * upload what they built: leaving while distant terrain loads froze the game. It now uploads while it waits.
 */
@Mixin(targets = "com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker", remap = false)
abstract class PriorityTaskPickerMixin {
    @Redirect(method = "startNextTask", at = @At(value = "INVOKE", target = "Ljava/lang/Integer;intValue()I"))
    private int dhturbo$leaveCores(Integer threads) {
        return HorizonFill.dhThreads(threads);
    }

    @Redirect(method = "shutdownNow", at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/core/util/threading/"
            + "PriorityTaskPicker$Executor;awaitTermination(JLjava/util/concurrent/TimeUnit;)Z"))
    private boolean dhturbo$uploadWhileWaiting(PriorityTaskPicker.Executor executor, long timeout, TimeUnit unit)
            throws InterruptedException {
        if (!RenderThreadTaskHandler.INSTANCE.isCurrentThread()) {
            return executor.awaitTermination(timeout, unit);
        }
        long start = System.nanoTime();
        while (!executor.awaitTermination(1, TimeUnit.MILLISECONDS)) {
            if (System.nanoTime() - start >= unit.toNanos(timeout)) {
                return false;
            }
            RenderThreadTaskHandler.INSTANCE.runRenderThreadTasks();
        }
        return true;
    }
}
