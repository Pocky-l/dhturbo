package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.file.fullDatafile.RemoteFullDataSourceProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.client.ClientTurboQueue;

/**
 * DH 3.4's {@code isRetrievalAllowed} casts the level's retrieval queue to its download queue, which fails on the
 * {@link ClientTurboQueue} wrapper with a {@code ClassCastException} on every LOD request, so no distant terrain loads in
 * multiplayer (GH #9). While this client generates, every position is allowed (the server's generation radius belongs to
 * the download queue, idle then); otherwise DH asks its own download queue. DH 3.3 has no such method: there
 * {@code DhMixinPlugin} skips this mixin without a warning.
 */
@Mixin(value = RemoteFullDataSourceProvider.class, remap = false)
abstract class RemoteFullDataSourceProviderMixin {
    @Inject(method = "isRetrievalAllowed", at = @At("HEAD"), cancellable = true)
    private void dhturbo$allowWhileGeneratingHere(long pos, CallbackInfoReturnable<Boolean> callback) {
        Object queue = ((GeneratedFullDataSourceProvider) (Object) this).worldGenQueueRef.get();
        if (queue instanceof ClientTurboQueue turbo && turbo.generating()) {
            callback.setReturnValue(true);
        }
    }

    @ModifyExpressionValue(method = "isRetrievalAllowed",
            at = @At(value = "INVOKE", target = "Ljava/util/concurrent/atomic/AtomicReference;get()Ljava/lang/Object;"))
    private Object dhturbo$downloadQueue(Object queue) {
        return queue instanceof ClientTurboQueue turbo ? turbo.remote() : queue;
    }
}
