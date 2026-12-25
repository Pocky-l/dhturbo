package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2;
import com.seibel.distanthorizons.core.level.IDhLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.DhIntegration;
import com.pockyl.dhturbo.dh.LevelMark;
import com.pockyl.dhturbo.dh.ProviderLevel;

/**
 * Marks every data source the provider loads with whether DH Turbo draws the provider's level, for
 * {@code FullDataSourceV2Mixin}, which acts only there. DH merges a tile into the sections above it through sections
 * loaded here ({@code get}), also on a dedicated server.
 */
@Mixin(value = FullDataSourceProviderV2.class, remap = false)
abstract class FullDataSourceProviderV2LevelMixin implements ProviderLevel {
    @Unique
    private static volatile boolean dhturbo$broken;

    @Shadow
    @Final
    protected IDhLevel level;

    @Override
    public IDhLevel dhturbo$level() {
        return level;
    }

    @Inject(method = "get(J)Lcom/seibel/distanthorizons/core/dataObjects/fullData/sources/FullDataSourceV2;",
            at = @At("RETURN"))
    private void dhturbo$markLevel(long pos, CallbackInfoReturnable<FullDataSourceV2> callback) {
        FullDataSourceV2 source = callback.getReturnValue();
        if (dhturbo$broken || source == null) {
            return;
        }
        try {
            ((LevelMark) source).dhturbo$markDrawn(DhIntegration.draws(level));
        } catch (Throwable e) {
            dhturbo$broken = true;
            DhTurbo.LOGGER.error("DH Turbo's level check for Distant Horizons data failed and is switched off", e);
        }
    }
}
