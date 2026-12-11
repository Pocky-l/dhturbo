package com.pockyl.dhturbo.features;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Memory-bounded LRU cache for replayed region vegetation blocks, keyed by
 * {@code (seed, dimension, regionX, regionZ)} to share cross-tile canopies deterministically.
 */
public final class VegetationRegionCache {
    public record RegionKey(long seed, ResourceKey<Level> dimension, int regionX, int regionZ) {}

    private final int maxRegions;
    private final Map<RegionKey, Map<Long, BlockState>> cache;

    public VegetationRegionCache(int maxRegions) {
        this.maxRegions = Math.max(16, maxRegions);
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<RegionKey, Map<Long, BlockState>> eldest) {
                return size() > VegetationRegionCache.this.maxRegions;
            }
        });
    }

    public Map<Long, BlockState> get(RegionKey key) {
        return cache.get(key);
    }

    public void put(RegionKey key, Map<Long, BlockState> writes) {
        cache.put(key, writes);
    }

    public void clear() {
        cache.clear();
    }

    public int size() {
        return cache.size();
    }
}
