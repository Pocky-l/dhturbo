package com.pockyl.dhturbo.surface;

import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.op.InterpolatedFunction;

import java.util.concurrent.atomic.AtomicLongArray;

/**
 * The preliminary surface level of the material rules: a rough terrain height on every chunk corner, interpolated in
 * between; the rules stop some blocks below it. The game searches a corner's height down the column again whenever it is
 * asked for; here the corners are kept, shared by all threads and tiles.
 */
final class PreliminarySurface {
    /** The game's cell: anything else is sampled as it is. */
    private static final int CELL = 16;
    private static final int CACHE_BITS = 7;
    private static final int CACHE_MASK = (1 << CACHE_BITS) - 1;
    /** What is left of a coordinate next to its slot: corners up to 67 million blocks away. */
    private static final int COORDINATE_BITS = 15;
    private static final long COORDINATE_MASK = (1L << COORDINATE_BITS) - 1;
    private static final long PRESENT = 1L << 62;

    private final SurfaceSampler sampler;
    private final DensityFunction level;
    /** The height on a corner; null when the level is not interpolated between chunk corners. */
    private final DensityFunction corners;
    /** Corner and level packed into one long, so threads can read and write without locks; the last one wins. */
    private final AtomicLongArray cache = new AtomicLongArray(1 << 2 * CACHE_BITS);

    PreliminarySurface(SurfaceSampler sampler, DensityFunction level) {
        this.sampler = sampler;
        this.level = level;
        DensityFunction function = level;
        while (function instanceof DensityFunctions.HolderHolder(Holder<DensityFunction> holder)) {
            function = holder.value();
        }
        this.corners = function instanceof InterpolatedFunction(DensityFunction input, int cellSizeXz, int cellSizeY)
                && cellSizeXz == CELL ? input : null;
    }

    /** The level at a block, interpolated between the corners of its chunk. */
    int at(int x, int z) {
        if (corners == null) {
            return Mth.floor(sampler.samplers().sampleValue(level, x, 0, z));
        }
        int cellX = x >> 4;
        int cellZ = z >> 4;
        boolean alongX = (x & 15) != 0;
        boolean alongZ = (z & 15) != 0;
        // Corners without weight are not needed: wide columns stand on corners.
        float northWest = corner(cellX, cellZ);
        float northEast = alongX ? corner(cellX + 1, cellZ) : northWest;
        float southWest = alongZ ? corner(cellX, cellZ + 1) : northWest;
        float southEast = !alongZ ? northEast : alongX ? corner(cellX + 1, cellZ + 1) : southWest;
        return Mth.floor(Mth.lerp2((x & 15) / 16.0F, (z & 15) / 16.0F, northWest, northEast, southWest, southEast));
    }

    private float corner(int cellX, int cellZ) {
        int slot = (cellX & CACHE_MASK) << CACHE_BITS | cellZ & CACHE_MASK;
        long key = PRESENT | (cellX >> CACHE_BITS & COORDINATE_MASK) << COORDINATE_BITS + Integer.SIZE
                | (cellZ >> CACHE_BITS & COORDINATE_MASK) << Integer.SIZE;
        long cached = cache.getOpaque(slot);
        if ((cached & -1L << Integer.SIZE) == key) {
            return Float.intBitsToFloat((int) cached);
        }
        float height = sampler.samplers().sampleValue(corners, cellX << 4, 0, cellZ << 4);
        cache.setOpaque(slot, key | Float.floatToRawIntBits(height) & 0xFFFFFFFFL);
        return height;
    }
}
