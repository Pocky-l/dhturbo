package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkPosQueue;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.locks.LockSupport;

/**
 * Distant Horizons waits until a changed chunk has settled before it makes a LOD of it, and asked without a pause whether it
 * had: one core and a sixth of all garbage went into that while chunks loaded. After a round without work the thread now
 * rests for a moment.
 */
@Mixin(value = ChunkUpdateQueueManager.class, remap = false)
abstract class ChunkUpdateQueueManagerMixin {
    @Unique
    private static final long REST_NANOS = 2_000_000L;

    @Shadow
    @Final
    public ChunkPosQueue preUpdateQueue;
    /** Chunks waiting before this round, or -1 when it had a chunk to look at. Only the queue's own thread uses it. */
    @Unique
    private int dhturbo$waiting;

    @Shadow
    public abstract int getQueuedCount();

    @Inject(method = "processQueue", at = @At("HEAD"))
    private void dhturbo$before(CallbackInfo callback) {
        dhturbo$waiting = preUpdateQueue.isEmpty() ? getQueuedCount() : -1;
    }

    @Inject(method = "processQueue", at = @At("RETURN"))
    private void dhturbo$rest(CallbackInfo callback) {
        if (dhturbo$waiting >= 0 && getQueuedCount() >= dhturbo$waiting) {
            LockSupport.parkNanos(REST_NANOS);
        }
    }
}
