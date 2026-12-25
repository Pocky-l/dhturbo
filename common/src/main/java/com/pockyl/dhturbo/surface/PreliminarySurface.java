package com.pockyl.dhturbo.surface;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;

import java.util.concurrent.atomic.AtomicLongArray;

/**
 * The preliminary surface level of {@code NoiseChunk}, without a noise chunk: a rough terrain height on every chunk
 * corner, interpolated in between; surface rules stop some blocks below it. The game's noise chunk evaluates the whole
 * terrain shape again for each of the 48 heights it tries on a corner outside its own chunk; with column caches the
 * shape is computed once per corner. Corners are shared by all threads and tiles.
 */
final class PreliminarySurface {
    /** The density from which vanilla counts a corner as ground. */
    private static final double SURFACE_DENSITY = 0.390625;
    private static final int CACHE_BITS = 7;
    private static final int CACHE_MASK = (1 << CACHE_BITS) - 1;
    private static final int COORDINATE_BITS = 22;
    private static final long COORDINATE_MASK = (1L << COORDINATE_BITS) - 1;
    private static final int LEVEL_BITS = 13;
    private static final int LEVEL_OFFSET = 1 << LEVEL_BITS - 1;
    private static final int NO_SURFACE = (1 << LEVEL_BITS) - 1;
    private static final long PRESENT = 1L << 62;

    private final ThreadLocal<Sampler> samplers;
    private final int minY;
    private final int height;
    private final int cellHeight;
    /** Corner and level packed into one long, so threads can read and write without locks; the last one wins. */
    private final AtomicLongArray cache = new AtomicLongArray(1 << 2 * CACHE_BITS);

    PreliminarySurface(NoiseRouter router, NoiseSettings settings) {
        DensityFunction density = router.initialDensityWithoutJaggedness();
        this.samplers = ThreadLocal.withInitial(() -> new Sampler(density.mapAll(new ColumnCachingVisitor())));
        this.minY = settings.minY();
        this.height = settings.height();
        this.cellHeight = settings.getCellHeight();
    }

    /** The level at a block, interpolated between the corners of its chunk. */
    int at(int x, int z) {
        int cellX = x >> 4;
        int cellZ = z >> 4;
        boolean alongX = (x & 15) != 0;
        boolean alongZ = (z & 15) != 0;
        // Corners without weight are not needed: wide columns stand on corners.
        double northWest = corner(cellX, cellZ);
        double northEast = alongX ? corner(cellX + 1, cellZ) : northWest;
        double southWest = alongZ ? corner(cellX, cellZ + 1) : northWest;
        double southEast = !alongZ ? northEast : alongX ? corner(cellX + 1, cellZ + 1) : southWest;
        return Mth.floor(Mth.lerp2((x & 15) / 16.0F, (z & 15) / 16.0F, northWest, northEast, southWest, southEast));
    }

    private int corner(int cellX, int cellZ) {
        int slot = (cellX & CACHE_MASK) << CACHE_BITS | cellZ & CACHE_MASK;
        long key = PRESENT | (cellX & COORDINATE_MASK) << COORDINATE_BITS + LEVEL_BITS
                | (cellZ & COORDINATE_MASK) << LEVEL_BITS;
        long cached = cache.getOpaque(slot);
        if ((cached & -1L << LEVEL_BITS) == key) {
            int level = (int) cached & NO_SURFACE;
            return level == NO_SURFACE ? Integer.MAX_VALUE : level - LEVEL_OFFSET;
        }
        int level = samplers.get().search(cellX << 4, cellZ << 4);
        int packed = level == Integer.MAX_VALUE ? NO_SURFACE : level + LEVEL_OFFSET;
        if (packed >= 0 && packed <= NO_SURFACE && (packed != NO_SURFACE || level == Integer.MAX_VALUE)) {
            cache.setOpaque(slot, key | packed);
        }
        return level;
    }

    /** One thread's density with its column caches, and the point it is asked for. */
    private final class Sampler implements DensityFunction.FunctionContext {
        private final DensityFunction density;
        private int x;
        private int y;
        private int z;

        Sampler(DensityFunction density) {
            this.density = density;
        }

        int search(int x, int z) {
            this.x = x;
            this.z = z;
            for (y = minY + height; y >= minY; y -= cellHeight) {
                if (density.compute(this) > SURFACE_DENSITY) {
                    return y;
                }
            }
            return Integer.MAX_VALUE;
        }

        @Override
        public int blockX() {
            return x;
        }

        @Override
        public int blockY() {
            return y;
        }

        @Override
        public int blockZ() {
            return z;
        }
    }
}
