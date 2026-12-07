package com.pockyl.dhturbo.terrain;

import com.pockyl.dhturbo.surface.SurfaceSampler;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

import java.util.concurrent.CompletableFuture;

/**
 * CPU {@link TerrainBackend} backed by {@link SurfaceSampler}.
 * Supports batch column sampling, secondary overhang/cave-floor detection, and 3D biome queries.
 */
public final class CpuTerrainBackend implements TerrainBackend {
    private static final BackendCapabilities CAPS = BackendCapabilities.cpuDefault();
    private final SurfaceSampler sampler;

    public CpuTerrainBackend(SurfaceSampler sampler) {
        this.sampler = sampler;
    }

    @Override
    @SuppressWarnings("unchecked")
    public CompletableFuture<TerrainSamples> sample(TerrainRequest request) {
        int w = request.width();
        int h = request.height();
        int total = request.columnCount();
        int[] heights = new int[total];
        int[] secondary = request.includeMultipleSurfaces() ? new int[total] : null;
        Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder<?>[total];

        int spacing = request.spacing();
        int hintY = sampler.seaLevel();
        for (int gz = 0; gz < h; gz++) {
            int bz = request.minZ() + gz * spacing;
            for (int gx = 0; gx < w; gx++) {
                int bx = request.minX() + gx * spacing;
                int idx = gz * w + gx;
                int topY = sampler.surfaceHeight(bx, bz, hintY);
                heights[idx] = topY;
                hintY = topY;
                biomes[idx] = sampler.biome(bx, Math.max(sampler.minY(), topY - 1), bz);
                if (secondary != null) {
                    secondary[idx] = findSecondarySurface(bx, bz, topY);
                }
            }
        }
        return CompletableFuture.completedFuture(new TerrainSamples(
                request.minX(), request.minZ(), spacing, w, h,
                heights, secondary, biomes, null, false
        ));
    }

    private int findSecondarySurface(int bx, int bz, int topY) {
        int minY = sampler.minY();
        int scanStart = topY - 6;
        if (scanStart <= minY + 4) {
            return TerrainSamples.NO_SECONDARY_SURFACE;
        }
        // Probe coarse vertical steps below the top surface for large overhangs / arches / exposed caves
        boolean wasAir = false;
        int step = 4;
        for (int y = scanStart; y >= minY; y -= step) {
            boolean solid = sampler.finalDensity(bx, y, bz) > 0.0;
            if (!solid) {
                wasAir = true;
            } else if (wasAir) {
                return Math.min(topY - 2, y + step);
            }
        }
        return TerrainSamples.NO_SECONDARY_SURFACE;
    }

    @Override
    public BackendCapabilities capabilities() {
        return CAPS;
    }

    @Override
    public int sampleHeight(int blockX, int blockZ, int hintY) {
        return sampler.surfaceHeight(blockX, blockZ, hintY);
    }

    @Override
    public Holder<Biome> sampleBiome(int blockX, int blockY, int blockZ) {
        return sampler.biome(blockX, blockY, blockZ);
    }

    @Override
    public int minY() { return sampler.minY(); }

    @Override
    public int maxY() { return sampler.maxY(); }

    @Override
    public int seaLevel() { return sampler.seaLevel(); }
}
