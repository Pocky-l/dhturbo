package com.pockyl.dhturbo.terrain;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

import java.util.concurrent.CompletableFuture;

/**
 * Hierarchical terrain sampler: evaluates a coarse stride first and selectively refines
 * regions with steep cliffs, biome boundaries, land/water transitions, or overhangs.
 */
public final class AdaptiveTerrainSampler {
    private static final int STEEP_DELTA_BLOCKS = 4;
    private final TerrainBackend backend;

    public AdaptiveTerrainSampler(TerrainBackend backend) {
        this.backend = backend;
    }

    /** Representative exposed floor, using the existing vertical density profile.
     * The largest dry opening avoids selecting a roof or a narrow crack. */
    public static int profileY(boolean[] solid, int minY, int sea) {
        int fallback = Math.max(minY, Math.min(minY + solid.length - 1, sea));
        int best = fallback, clearance = 0;
        for (int i = solid.length - 1; i >= 0;) {
            if (solid[i]) { i--; continue; }
            int end = i + 1;
            while (i >= 0 && !solid[i]) i--;
            if (i < 0) break;
            int floor = Math.max(i + 1, sea - minY);
            if (end - floor > clearance) {
                clearance = end - floor;
                best = minY + floor;
            }
        }
        return best;
    }

    @SuppressWarnings("unchecked")
    public CompletableFuture<TerrainSamples> sampleAdaptive(TerrainRequest request, int coarseStep) {
        if (coarseStep <= 1 || request.width() < 4 || request.height() < 4) {
            return backend.sample(request);
        }
        int w = request.width();
        int h = request.height();
        int total = w * h;
        int[] heights = new int[total];
        int[] secondary = request.includeMultipleSurfaces() ? new int[total] : null;
        Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder<?>[total];
        boolean[] subdivided = new boolean[total];

        int spacing = request.spacing();
        int seaLevel = backend.seaLevel();
        int hint = seaLevel;

        // Pass 1: Coarse grid
        for (int gz = 0; gz < h; gz += coarseStep) {
            int bz = request.minZ() + gz * spacing;
            for (int gx = 0; gx < w; gx += coarseStep) {
                int bx = request.minX() + gx * spacing;
                int idx = gz * w + gx;
                int y = backend.sampleHeight(bx, bz, hint);
                heights[idx] = y;
                hint = y;
                biomes[idx] = backend.sampleBiome(bx, Math.max(backend.minY(), y - 1), bz);
                if (secondary != null) {
                    secondary[idx] = TerrainSamples.NO_SECONDARY_SURFACE;
                }
            }
        }

        // Pass 2: Subdivide cells that cross cliffs, biomes, or sea level; interpolate flat cells
        for (int gz = 0; gz < h; gz += coarseStep) {
            int zEnd = Math.min(h - 1, gz + coarseStep);
            for (int gx = 0; gx < w; gx += coarseStep) {
                int xEnd = Math.min(w - 1, gx + coarseStep);
                boolean needsExact = cellNeedsSubdivision(heights, biomes, w, gx, gz, xEnd, zEnd, seaLevel);
                for (int cz = gz; cz <= zEnd; cz++) {
                    for (int cx = gx; cx <= xEnd; cx++) {
                        int idx = cz * w + cx;
                        if (cx == gx && cz == gz) {
                            continue;
                        }
                        if (cx == xEnd && cz == gz && cx % coarseStep == 0) {
                            continue;
                        }
                        if (cx == gx && cz == zEnd && cz % coarseStep == 0) {
                            continue;
                        }
                        if (cx == xEnd && cz == zEnd && cx % coarseStep == 0 && cz % coarseStep == 0) {
                            continue;
                        }
                        if (needsExact) {
                            subdivided[idx] = true;
                            int bx = request.minX() + cx * spacing;
                            int bz = request.minZ() + cz * spacing;
                            int y = backend.sampleHeight(bx, bz, heights[gz * w + gx]);
                            heights[idx] = y;
                            biomes[idx] = backend.sampleBiome(bx, Math.max(backend.minY(), y - 1), bz);
                        } else {
                            // Smooth bilinear interpolation on flat single-biome interiors
                            int y00 = heights[gz * w + gx];
                            int y10 = heights[gz * w + xEnd];
                            int y01 = heights[zEnd * w + gx];
                            int y11 = heights[zEnd * w + xEnd];
                            float tx = xEnd == gx ? 0f : (float) (cx - gx) / (xEnd - gx);
                            float tz = zEnd == gz ? 0f : (float) (cz - gz) / (zEnd - gz);
                            float y0 = y00 + (y10 - y00) * tx;
                            float y1 = y01 + (y11 - y01) * tx;
                            heights[idx] = Math.round(y0 + (y1 - y0) * tz);
                            biomes[idx] = biomes[gz * w + gx];
                        }
                    }
                }
            }
        }

        return CompletableFuture.completedFuture(new TerrainSamples(
                request.minX(), request.minZ(), spacing, w, h,
                heights, secondary, biomes, subdivided, false
        ));
    }

    private static boolean cellNeedsSubdivision(
            int[] heights, Holder<Biome>[] biomes, int w,
            int x0, int z0, int x1, int z1, int seaLevel
    ) {
        int h00 = heights[z0 * w + x0];
        int h10 = heights[z0 * w + x1];
        int h01 = heights[z1 * w + x0];
        int h11 = heights[z1 * w + x1];
        int minH = Math.min(Math.min(h00, h10), Math.min(h01, h11));
        int maxH = Math.max(Math.max(h00, h10), Math.max(h01, h11));
        if (maxH - minH >= STEEP_DELTA_BLOCKS) {
            return true;
        }
        // Water-land boundary crossing
        if (minH <= seaLevel && maxH >= seaLevel) {
            return true;
        }
        Holder<Biome> b00 = biomes[z0 * w + x0];
        return !b00.equals(biomes[z0 * w + x1])
                || !b00.equals(biomes[z1 * w + x0])
                || !b00.equals(biomes[z1 * w + x1]);
    }
}
