package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2;
import com.seibel.distanthorizons.core.level.IDhLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.DhIntegration;
import com.pockyl.dhturbo.dh.HorizonFill;

/**
 * Distant Horizons reads the section next door, at the same detail level, to leave out the faces along a shared edge. Where
 * the detail level changes that section often has no data of its own: our tiles stay in their section, nothing is copied
 * down from the coarser one. An empty neighbour reads as open air and the edge gets a wall, which shows as a straight bright
 * line on water. So a missing neighbour is read from the section above it, for this one look only. Only in levels DH Turbo
 * draws ({@link DhIntegration#draws}): where DH's own generator fills the level, its sections are read as DH reads them.
 */
@Mixin(value = FullDataSourceProviderV2.class, remap = false)
abstract class FullDataSourceProviderV2Mixin {
    @Unique
    private static volatile boolean dhturbo$broken;

    @Shadow
    @Final
    protected IDhLevel level;

    @Inject(method = "getAdjForDirection", at = @At("RETURN"))
    private void dhturbo$neighbourFromAbove(long pos, EDhDirection direction, CallbackInfoReturnable<FullDataSourceV2> callback) {
        FullDataSourceV2 neighbour = callback.getReturnValue();
        // During a fill nearly every neighbour is missing and sections are replaced within seconds anyway; the tree rebuilds
        // the edges between detail levels when it is through.
        if (dhturbo$broken || neighbour == null || !neighbour.isEmpty || HorizonFill.filling()) {
            return;
        }
        try {
            if (!DhIntegration.draws(level)) {
                return;
            }
            try (FullDataSourceV2 above = ((FullDataSourceProviderV2) (Object) this).get(DhSectionPos.getParentPos(pos))) {
                if (above != null && !above.isEmpty) {
                    neighbour.updateFromDataSource(above);
                    if (neighbour.mapping.isEmpty()) {
                        // Nothing there either: the neighbour stays missing. DH up to 3.4.0 warned about its filler, once per section.
                        neighbour.isEmpty = true;
                    } else {
                        // Only the shared edge is looked at; the whole section would cost a full colour pass.
                        neighbour.clearAllNonAdjData(direction);
                    }
                }
            }
        } catch (Throwable e) {
            dhturbo$broken = true;
            DhTurbo.LOGGER.error("DH Turbo's look at neighbouring sections failed and is switched off", e);
        }
    }
}
