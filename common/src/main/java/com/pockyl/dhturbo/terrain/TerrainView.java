package com.pockyl.dhturbo.terrain;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

/**
 * Read-only view over terrain height and biome queries, backed by pre-sampled {@link TerrainSamples}
 * with fallback to a {@link TerrainBackend}.
 */
public final class TerrainView {
    private final TerrainBackend backend;
    private final TerrainSamples samples;

    public TerrainView(TerrainBackend backend, TerrainSamples samples) {
        this.backend = backend;
        this.samples = samples;
    }

    public int surfaceHeight(int blockX, int blockZ, int hintY) {
        if (samples != null) {
            int dx = blockX - samples.minX();
            int dz = blockZ - samples.minZ();
            int spacing = samples.spacing();
            if (dx >= 0 && dz >= 0 && dx % spacing == 0 && dz % spacing == 0) {
                int gx = dx / spacing;
                int gz = dz / spacing;
                if (gx < samples.width() && gz < samples.height()) {
                    return samples.topHeightAt(gx, gz);
                }
            }
        }
        return backend.sampleHeight(blockX, blockZ, hintY);
    }

    public Holder<Biome> biome(int blockX, int blockY, int blockZ) {
        if (samples != null) {
            int dx = blockX - samples.minX();
            int dz = blockZ - samples.minZ();
            int spacing = samples.spacing();
            if (dx >= 0 && dz >= 0 && dx % spacing == 0 && dz % spacing == 0) {
                int gx = dx / spacing;
                int gz = dz / spacing;
                if (gx < samples.width() && gz < samples.height()) {
                    return samples.biomeAt(gx, gz);
                }
            }
        }
        return backend.sampleBiome(blockX, blockY, blockZ);
    }

    public int minY() { return backend.minY(); }
    public int maxY() { return backend.maxY(); }
    public int seaLevel() { return backend.seaLevel(); }
}
