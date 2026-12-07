package com.pockyl.dhturbo.terrain;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

import java.util.concurrent.CompletableFuture;

/**
 * Shared terrain sampling backend abstraction consumed by SurfaceSampler, AdaptiveTerrainSampler,
 * and optional GPU/OpenCL offload (SuperChunk).
 */
public interface TerrainBackend {

    CompletableFuture<TerrainSamples> sample(TerrainRequest request);

    BackendCapabilities capabilities();

    int sampleHeight(int blockX, int blockZ, int hintY);

    Holder<Biome> sampleBiome(int blockX, int blockY, int blockZ);

    int minY();

    int maxY();

    int seaLevel();
}
