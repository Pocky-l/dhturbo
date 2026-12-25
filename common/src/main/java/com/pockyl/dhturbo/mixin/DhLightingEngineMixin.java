package com.pockyl.dhturbo.mixin;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.generation.DhLightingEngine;
import com.seibel.distanthorizons.core.util.FullDataPointUtil;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;

/**
 * Distant Horizons lights every full-detail tile it stores, column by column: the light of the first column floods its
 * still dark neighbours up to 14 columns far, the next column floods them again a little brighter, and so on, though the
 * open air above all of them ends up fully lit anyway. That took more than half of the time of storing a tile. Here all
 * open air is lit before the first flood, so light only spreads where something is in the way. The result is the same but
 * for a cave with two kinds of air above each other, whose lower one can get a little brighter.
 */
@Mixin(value = DhLightingEngine.class, remap = false)
abstract class DhLightingEngineMixin {
    @Inject(method = "recursivelyLightAdjacentDataPoints", at = @At("HEAD"))
    private void dhturbo$lightOpenAirFirst(FullDataSourceV2 tile, BitSet airIds, int x, int z, long lit, CallbackInfo callback) {
        // Only the flood from the open air of the first column, before all others.
        if (x != 0 || z != 0) {
            return;
        }
        int light = FullDataPointUtil.getSkyLight(lit);
        LongArrayList first = tile.dataPoints[0];
        if (first == null || first.isEmpty() || first.getLong(0) != lit) {
            return;
        }
        for (LongArrayList column : tile.dataPoints) {
            if (column == null || column.isEmpty()) {
                continue;
            }
            long top = column.getLong(0);
            if (airIds.get(FullDataPointUtil.getId(top)) && FullDataPointUtil.getSkyLight(top) < light) {
                column.set(0, FullDataPointUtil.setSkyLight(top, light));
            }
        }
    }
}
