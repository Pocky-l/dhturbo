package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.core.util.RenderDataPointReducingList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps the open air under floating things when Distant Horizons reduces a column to the few layers it may draw.
 * <p>
 * It joins neighbouring layers of the same opacity, drops small layers between two equal neighbours, and when that is
 * not enough joins the lowest layer with the next visible one above it. The last two do not care how much open air they
 * close, so a floating structure of several see-through blocks was stretched down to the ground as a thin pillar. Here a
 * high gap is no small layer, and the last step first joins layers that touch, from the bottom as before, and then drops
 * the thinnest layer that hangs between two gaps. That always gets down to two layers; only a column that may have a
 * single one is still joined across the air.
 */
@Mixin(value = RenderDataPointReducingList.class, remap = false)
abstract class RenderDataPointReducingListMixin {
    /** Open air of this many blocks is never closed for the sake of fewer layers. */
    @Unique
    private static final int DHTURBO$OPEN_AIR = 16;

    @Shadow
    public abstract int getSizeWithoutAir();

    @Shadow
    public abstract int getLowest();

    @Shadow
    public abstract int getHigher(int index);

    @Shadow
    public abstract int getLower(int index);

    @Shadow
    public abstract int getMinY(int index);

    @Shadow
    public abstract int getSize(int index);

    @Shadow
    public abstract boolean isIndexVisible(int index);

    @Shadow
    public abstract void setMinY(int index, int minY);

    @Shadow
    public abstract void resortSize(int index);

    @Shadow
    public abstract void remove(int index);

    /** Without a layer below it, Distant Horizons leaves a layer alone and goes on with the next one. */
    @WrapOperation(method = "removeLeastImportantSegments", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/util/RenderDataPointReducingList;getLower(I)I"))
    private int dhturbo$keepHighGap(RenderDataPointReducingList list, int layer, Operation<Integer> original) {
        return !isIndexVisible(layer) && getSize(layer) >= DHTURBO$OPEN_AIR
                ? RenderDataPointReducingList.NULL : original.call(list, layer);
    }

    @Inject(method = "forceBottomToMerge", at = @At("HEAD"), cancellable = true)
    private void dhturbo$keepAirGaps(int target, CallbackInfo callback) {
        while (getSizeWithoutAir() > target) {
            if (!dhturbo$joinLowestTouching() && !dhturbo$dropThinnestFloating()) {
                return;
            }
        }
        callback.cancel();
    }

    /** Stretches the upper one of the lowest two visible layers that touch over the lower one. */
    @Unique
    private boolean dhturbo$joinLowestTouching() {
        for (int lower = getLowest(); lower != RenderDataPointReducingList.NULL; lower = getHigher(lower)) {
            int higher = getHigher(lower);
            if (higher != RenderDataPointReducingList.NULL && isIndexVisible(lower) && isIndexVisible(higher)) {
                dhturbo$stretchOver(higher, lower);
                return true;
            }
        }
        return false;
    }

    /** Turns the thinnest visible layer with a gap below and above it into air. */
    @Unique
    private boolean dhturbo$dropThinnestFloating() {
        int thinnest = RenderDataPointReducingList.NULL;
        for (int layer = getLowest(); layer != RenderDataPointReducingList.NULL; layer = getHigher(layer)) {
            if (isIndexVisible(layer) && dhturbo$isGap(getLower(layer)) && dhturbo$isGap(getHigher(layer))
                    && (thinnest == RenderDataPointReducingList.NULL || getSize(layer) < getSize(thinnest))) {
                thinnest = layer;
            }
        }
        if (thinnest == RenderDataPointReducingList.NULL) {
            return false;
        }
        int gap = getHigher(thinnest);
        dhturbo$stretchOver(gap, thinnest);
        dhturbo$stretchOver(gap, getLower(gap));
        return true;
    }

    @Unique
    private boolean dhturbo$isGap(int layer) {
        return layer != RenderDataPointReducingList.NULL && !isIndexVisible(layer);
    }

    @Unique
    private void dhturbo$stretchOver(int higher, int lower) {
        setMinY(higher, getMinY(lower));
        resortSize(higher);
        remove(lower);
    }
}
