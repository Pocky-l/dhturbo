package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.api.internal.chunkUpdating.WorldChunkUpdateManager;
import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.DhIntegration;
import com.pockyl.dhturbo.dh.ProviderLevel;

/**
 * Distant Horizons asks for no distant terrain while more than a hundred of the game's chunks wait to become LODs: its own
 * generator would make more of them. After a fast flight that queue only grew, and the hole the player had flown into stayed.
 * DH Turbo's tiles never go through the queue, so in the levels it draws they do not wait for it.
 */
@Mixin(value = GeneratedFullDataSourceProvider.class, remap = false)
abstract class GeneratedFullDataSourceProviderMixin {
    @Unique
    private static volatile boolean dhturbo$broken;

    @Redirect(method = "canQueueRetrievalNow(Z)Z", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/api/internal/chunkUpdating/WorldChunkUpdateManager;getTotalQueuedCount()I"))
    private int dhturbo$ownQueue(WorldChunkUpdateManager manager) {
        if (!dhturbo$broken) {
            try {
                if (this instanceof ProviderLevel provider && DhIntegration.draws(provider.dhturbo$level())) {
                    return 0;
                }
            } catch (Throwable e) {
                dhturbo$broken = true;
                DhTurbo.LOGGER.error("DH Turbo's hook into Distant Horizons' queue failed and is switched off", e);
            }
        }
        return manager.getTotalQueuedCount();
    }
}
