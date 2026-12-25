package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Vanilla's End island function. For every column vanilla asks a noise at the 25 x 25 grid points around it whether an
 * island stands there; neighbouring columns ask the same points again. Here the answers are kept as bits in pages, and
 * a column only visits the islands that exist.
 * <p>
 * Shared by all threads: a page is immutable once published, two threads building the same one is harmless.
 */
final class EndIslands {
    private static final int REACH = 12;
    private static final int PAGE_BITS = 6;
    private static final int PAGE_SIZE = 1 << PAGE_BITS;
    private static final int PAGES = 256;
    /** No islands around the main one: squared distance in grid points. */
    private static final long EMPTY_RING = 4096L;
    private static final float ISLAND_THRESHOLD = -0.9F;

    private record Page(int x, int z, long[] islands) {
    }

    private final SimplexNoise noise;
    private final AtomicReferenceArray<Page> pages = new AtomicReferenceArray<>(PAGES);

    EndIslands(SimplexNoise noise) {
        this.noise = noise;
    }

    double value(int blockX, int blockZ) {
        return ((double) height(blockX / 8, blockZ / 8) - 8.0) / 128.0;
    }

    private float height(int x, int z) {
        int gridX = x / 2;
        int gridZ = z / 2;
        int inX = x % 2;
        int inZ = z % 2;
        float height = 100.0F - Mth.sqrt((float) (x * x + z * z)) * 8.0F;
        height = Mth.clamp(height, -100.0F, 80.0F);
        int firstZ = gridZ - REACH;
        int lastZ = gridZ + REACH;
        for (int pageZ = firstZ >> PAGE_BITS; pageZ <= lastZ >> PAGE_BITS; pageZ++) {
            int from = Math.max(firstZ, pageZ << PAGE_BITS) & PAGE_SIZE - 1;
            int to = Math.min(lastZ, (pageZ << PAGE_BITS) + PAGE_SIZE - 1) & PAGE_SIZE - 1;
            long window = -1L >>> PAGE_SIZE - 1 - to & -1L << from;
            Page page = null;
            for (int dx = -REACH; dx <= REACH; dx++) {
                int islandX = gridX + dx;
                if (page == null || page.x != islandX >> PAGE_BITS) {
                    page = page(islandX >> PAGE_BITS, pageZ);
                }
                long islands = page.islands[islandX & PAGE_SIZE - 1] & window;
                while (islands != 0) {
                    int islandZ = (pageZ << PAGE_BITS) + Long.numberOfTrailingZeros(islands);
                    islands &= islands - 1;
                    height = Math.max(height, island(islandX, islandZ, inX - dx * 2, inZ - (islandZ - gridZ) * 2));
                }
            }
        }
        return height;
    }

    private static float island(long gridX, long gridZ, float toX, float toZ) {
        float slope = (Mth.abs((float) gridX) * 3439.0F + Mth.abs((float) gridZ) * 147.0F) % 13.0F + 9.0F;
        return Mth.clamp(100.0F - Mth.sqrt(toX * toX + toZ * toZ) * slope, -100.0F, 80.0F);
    }

    private Page page(int x, int z) {
        int index = (x * 0x9E3779B1 + z * 0x85EBCA6B) >>> 24;
        Page page = pages.get(index);
        if (page == null || page.x != x || page.z != z) {
            page = new Page(x, z, islands(x, z));
            pages.set(index, page);
        }
        return page;
    }

    private long[] islands(int pageX, int pageZ) {
        long[] islands = new long[PAGE_SIZE];
        for (int i = 0; i < PAGE_SIZE; i++) {
            long x = ((long) pageX << PAGE_BITS) + i;
            long row = 0;
            for (int j = 0; j < PAGE_SIZE; j++) {
                long z = ((long) pageZ << PAGE_BITS) + j;
                if (x * x + z * z > EMPTY_RING && noise.getValue((double) x, (double) z) < ISLAND_THRESHOLD) {
                    row |= 1L << j;
                }
            }
            islands[i] = row;
        }
        return islands;
    }
}
