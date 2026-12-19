package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.dataObjects.transformers.FullDataToRenderDataTransformer;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos;
import com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IBiomeWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.pockyl.dhturbo.client.PlantTint;
import com.pockyl.dhturbo.client.IslandGap;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPosMutable;
import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * Soft plant colours in LOD columns ({@link PlantTint}) for DH 3.4; {@code FullDataToRenderDataTransformerMixin} is the
 * DH 3.3 version, {@code DhMixinPlugin} applies the one whose call counts match. DH 3.4 added two {@code getBlockColor}
 * calls in front of the old ones in {@code setRenderColumnView}: a block DH draws as water (0) and a water surface
 * plant whose colour tints the water (1), then as in 3.3 a snow layer (2), a water surface plant (3), a skipped block
 * (4) and a drawn block (5). {@code ColorUtil.setAlpha} and {@code getMaterialId} keep their 3.3 ordinals.
 */
@Mixin(value = FullDataToRenderDataTransformer.class, remap = false)
abstract class FullDataToRenderDataTransformerV34Mixin {
    @Unique
    private static final String GET_BLOCK_COLOR = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/world/IClientLevelWrapper;"
            + "getBlockColor(Lcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPos;"
            + "Lcom/seibel/distanthorizons/core/wrapperInterfaces/world/IBiomeWrapper;"
            + "Lcom/seibel/distanthorizons/core/dataObjects/fullData/sources/FullDataSourceV2;"
            + "Lcom/seibel/distanthorizons/core/wrapperInterfaces/block/IBlockStateWrapper;)I";

    // DH 3.4 extends the previous opaque run down to a dark underground sample. In a
    // Skylands column that run can be the underside of an island, far above the sea.
    @WrapOperation(method = "setRenderColumnView", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/util/RenderDataPointUtil;setYMin(JI)J"))
    private static long dhturbo$keepSkyGap(long point, int bottom, Operation<Long> original,
            IClientLevelWrapper level, boolean models, FullDataSourceV2 source, int x, int z,
            ColumnRenderView output, LongArrayList input, DhBlockPosMutable cursor) {
        // DH sets cursor.y to the last block of the current run. Compare its exclusive
        // top, not its bottom: a thick contiguous layer is not an air gap.
        int previous = RenderDataPointUtil.getYMin(point);
        return IslandGap.preserve(previous, cursor.getY() + 1 - level.getMinHeight())
                ? point : original.call(point, bottom);
    }

    @Inject(method = "setRenderColumnView", at = @At("HEAD"))
    private static void dhturbo$startColumn(CallbackInfo callback) {
        PlantTint.onColumn();
    }

    @WrapOperation(method = "setRenderColumnView", at = @At(value = "INVOKE", target = GET_BLOCK_COLOR, ordinal = 4))
    private static int dhturbo$skippedColor(IClientLevelWrapper level, DhBlockPos pos, IBiomeWrapper biome,
                                            FullDataSourceV2 source, IBlockStateWrapper block, Operation<Integer> original) {
        return PlantTint.onIgnoredColor(block, original.call(level, pos, biome, source, block));
    }

    @WrapOperation(method = "setRenderColumnView", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/coreapi/util/ColorUtil;setAlpha(II)I", ordinal = 1))
    private static int dhturbo$tintBelow(int color, int alpha, Operation<Integer> original) {
        return PlantTint.onTintBelow(original.call(color, alpha));
    }

    @WrapOperation(method = "setRenderColumnView", at = @At(value = "INVOKE", target = GET_BLOCK_COLOR, ordinal = 5))
    private static int dhturbo$drawnColor(IClientLevelWrapper level, DhBlockPos pos, IBiomeWrapper biome,
                                          FullDataSourceV2 source, IBlockStateWrapper block, Operation<Integer> original) {
        return PlantTint.onGroundColor(block, original.call(level, pos, biome, source, block));
    }

    @WrapOperation(method = "setRenderColumnView", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/block/IBlockStateWrapper;getMaterialId()B", ordinal = 1))
    private static byte dhturbo$material(IBlockStateWrapper block, Operation<Byte> original) {
        return PlantTint.onMaterial(original.call(block));
    }
}
