package com.pockyl.dhturbo.features;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Sparse block-write capture for deterministic virtual feature replay.
 * Keeps current-feature writes isolated from committed region writes.
 */
public final class FeatureWriteCapture {
    private final Map<Long, BlockState> regionWrites = new HashMap<>();
    private final Map<Long, BlockState> currentFeatureWrites = new HashMap<>();

    public void beginFeature() {
        currentFeatureWrites.clear();
    }

    public void setBlock(BlockPos pos, BlockState state) {
        currentFeatureWrites.put(pos.asLong(), state);
    }

    public BlockState getBlock(BlockPos pos) {
        long key = pos.asLong();
        BlockState cur = currentFeatureWrites.get(key);
        if (cur != null) {
            return cur;
        }
        return regionWrites.get(key);
    }

    public void commitFeature() {
        regionWrites.putAll(currentFeatureWrites);
        currentFeatureWrites.clear();
    }

    public void rollbackFeature() {
        currentFeatureWrites.clear();
    }

    public Map<Long, BlockState> committedWrites() {
        return Collections.unmodifiableMap(regionWrites);
    }
}
