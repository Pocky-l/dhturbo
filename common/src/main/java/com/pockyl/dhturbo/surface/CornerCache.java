package com.pockyl.dhturbo.surface;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The last cell corners of a {@link ProfileTerrain}. A corner costs dozens of 3D noises, and within a few milliseconds
 * the same ones are asked for by the tile, by the features replayed on it, by its structures and by the tiles next to it.
 * <p>
 * Thread-safe without locks: a corner two threads miss at once is computed twice.
 */
final class CornerCache {
    /**
     * Corners per side of the square that fits without overwriting itself: a tile with features needs up to 57, and
     * several tiles are worked on at once. Full it takes 3 to 5 MB.
     */
    private static final int SIZE = 128;

    /** Computes a corner. */
    @FunctionalInterface
    interface Source {
        double[] at(int x, int z);
    }

    private record Corner(int x, int z, double[] values) {
    }

    private final int cellWidth;
    private final Source source;
    private final AtomicReferenceArray<Corner> corners = new AtomicReferenceArray<>(SIZE * SIZE);

    CornerCache(int cellWidth, Source source) {
        this.cellWidth = cellWidth;
        this.source = source;
    }

    double[] get(int x, int z) {
        int slot = Math.floorMod(Math.floorDiv(x, cellWidth), SIZE) + Math.floorMod(Math.floorDiv(z, cellWidth), SIZE) * SIZE;
        Corner known = corners.get(slot);
        if (known == null || known.x != x || known.z != z) {
            known = new Corner(x, z, source.at(x, z));
            corners.set(slot, known);
        }
        return known.values;
    }
}
