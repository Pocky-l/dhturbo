package com.pockyl.dhturbo.features;

import com.pockyl.dhturbo.terrain.TerrainBackend;
import com.pockyl.dhturbo.terrain.TerrainView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import java.util.List;

/**
 * Reproduces vanilla {@code ChunkGenerator#applyBiomeDecoration} RNG seeding and step/index
 * ordering so selective feature replay never shifts RNG sequences for subsequent features.
 */
public final class DeterministicFeatureReplay {
    private DeterministicFeatureReplay() {
    }

    /**
     * Computes the exact per-chunk decoration seed and per-feature RNG matching vanilla 1.20.1.
     */
    public static void seedFeature(WorldgenRandom random, long decorationSeed, int featureIndex, int stepIndex) {
        random.setFeatureSeed(decorationSeed, featureIndex, stepIndex);
    }

    public static WorldgenRandom featureRng(long worldSeed, int chunkX, int chunkZ, int stepIndex, int featureIndex) {
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(worldSeed));
        long decorationSeed = random.setDecorationSeed(worldSeed, chunkX << 4, chunkZ << 4);
        seedFeature(random, decorationSeed, featureIndex, stepIndex);
        return random;
    }

    /**
     * Selects replay-eligible entries for a chunk's primary biome without altering original indices.
     */
    public static List<FeatureExecutionPlan.Entry> replayableEntries(
            FeatureExecutionPlan plan,
            TerrainView view,
            TerrainBackend backend,
            int chunkX,
            int chunkZ
    ) {
        int cx = (chunkX << 4) + 8;
        int cz = (chunkZ << 4) + 8;
        int y = view != null ? view.surfaceHeight(cx, cz, backend.seaLevel()) : backend.sampleHeight(cx, cz, backend.seaLevel());
        Holder<Biome> biome = view != null
                ? view.biome(cx, y, cz)
                : backend.sampleBiome(cx, y, cz);
        ResourceLocation biomeId = biome.unwrapKey().map(k -> k.location()).orElse(null);
        if (biomeId == null) {
            return List.of();
        }
        return plan.entriesForBiome(biomeId).stream()
                .filter(FeatureExecutionPlan.Entry::supportsVirtualReplay)
                .toList();
    }

    public static BlockPos chunkOrigin(int chunkX, int chunkZ) {
        return new BlockPos(chunkX << 4, 0, chunkZ << 4);
    }
}
