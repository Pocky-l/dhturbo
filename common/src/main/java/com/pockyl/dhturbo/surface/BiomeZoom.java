package com.pockyl.dhturbo.surface;

import net.minecraft.core.Holder;
import net.minecraft.util.LinearCongruentialGenerator;
import net.minecraft.world.level.biome.Biome;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * The biome of a block as the level reports it: vanilla's {@code BiomeManager} moves the borders between the 4-block
 * biome quarts around at random, taking the nearest of the 8 quarts around the block with every quart's middle shifted
 * by a hash. Same results, less work: where all 8 quarts hold one biome (most of the world) no distance is needed, and
 * elsewhere the shifts are computed once per group of 64 blocks.
 * <p>
 * Shared by all threads; each uses its own {@link View}.
 */
final class BiomeZoom {
    private static final int CACHE_SIZE = 1 << 16;
    /** Quart coordinates that fit the packed cache entries: a little more than the world border. */
    private static final int MAX_QUART = 1 << 23;
    private static final int MAX_QUART_Y = 1 << 11;
    private static final long PRESENT = 1L << 62;
    private static final int MAX_BIOMES = 1 << 16;

    private final SurfaceSampler sampler;
    private final long seed;
    /**
     * Biomes of quarts, one long per entry (position and biome number), so threads share it without locks: tiles and
     * bands of a tile overlap at their edges, and sampling a biome costs microseconds.
     */
    private final AtomicLongArray quarts = new AtomicLongArray(CACHE_SIZE);
    private final Map<Holder<Biome>, Integer> numbers = new ConcurrentHashMap<>();
    private volatile Holder<Biome>[] biomes = holders(0);

    /** @param seed the level's biome zoom seed ({@code BiomeManager.obfuscateSeed}) */
    BiomeZoom(SurfaceSampler sampler, long seed) {
        this.sampler = sampler;
        this.seed = seed;
    }

    @SuppressWarnings("unchecked")
    private static Holder<Biome>[] holders(int size) {
        return (Holder<Biome>[]) new Holder[size];
    }

    private Holder<Biome> quart(int x, int y, int z) {
        if (x < -MAX_QUART || x >= MAX_QUART || z < -MAX_QUART || z >= MAX_QUART || y < -MAX_QUART_Y || y >= MAX_QUART_Y) {
            return sampler.noiseBiome(x, y, z);
        }
        int slot = ((x & 255) << 8 | z & 255) ^ (y * 0x9E35 & 0xFFFF);
        long key = PRESENT | (x >> 8 & 0xFFFFL) << 44 | (z >> 8 & 0xFFFFL) << 28 | (y & 0xFFFL) << 16;
        long cached = quarts.getAcquire(slot);
        if ((cached & ~0xFFFFL) == key) {
            return biomes[(int) cached & 0xFFFF];
        }
        Holder<Biome> biome = sampler.noiseBiome(x, y, z);
        int number = number(biome);
        if (number < MAX_BIOMES) {
            // Release: a thread that reads the number must find the biome in the list.
            quarts.setRelease(slot, key | number);
        }
        return biome;
    }

    private int number(Holder<Biome> biome) {
        Integer known = numbers.get(biome);
        if (known != null) {
            return known;
        }
        synchronized (numbers) {
            known = numbers.get(biome);
            if (known == null) {
                known = biomes.length;
                Holder<Biome>[] more = Arrays.copyOf(biomes, known + 1);
                more[known] = biome;
                biomes = more;
                numbers.put(biome, known);
            }
            return known;
        }
    }

    View view() {
        return new View();
    }

    /** One thread's access, remembering the groups of 4x4x4 blocks (half a quart off the quarts) it met last. */
    final class View {
        /** A row of a tile across, two along, eight up: neighbouring columns and the blocks below find their group. */
        private static final int GROUPS = 1 << 9;

        private final int[] groupX = new int[GROUPS];
        private final int[] groupY = new int[GROUPS];
        private final int[] groupZ = new int[GROUPS];
        private final byte[] state = new byte[GROUPS];
        private static final byte SINGLE = 1;
        private static final byte MIXED = 2;
        private final Holder<Biome>[] single = holders(GROUPS);
        /** Shifts of the 8 quarts of mixed groups: x, y, z each. */
        private final double[][] shifts = new double[GROUPS][];
        private int lowest;

        /** The biome of a block, for callers asking for many blocks close to each other. */
        Holder<Biome> dense(int blockX, int blockY, int blockZ) {
            int x = blockX - 2 >> 2;
            int y = blockY - 2 >> 2;
            int z = blockZ - 2 >> 2;
            int group = x & 31 | (z & 1) << 5 | (y & 7) << 6;
            if (state[group] == 0 || groupX[group] != x || groupY[group] != y || groupZ[group] != z) {
                load(group, x, y, z);
            }
            if (state[group] == SINGLE) {
                lowest = (y << 2) + 2;
                return single[group];
            }
            lowest = blockY;
            return nearest(blockX, blockY, blockZ, shifts[group]);
        }

        /** The lowest block straight below the last {@link #dense} one that is known to have the same biome. */
        int lowest() {
            return lowest;
        }

        /** The biome of a single block, sampling no more than the quart it comes from. */
        Holder<Biome> sparse(int blockX, int blockY, int blockZ) {
            double[] shift = shifts[0] == null ? shifts[0] = new double[24] : shifts[0];
            // The buffer belongs to group 0.
            state[0] = 0;
            shifts(shift, blockX - 2 >> 2, blockY - 2 >> 2, blockZ - 2 >> 2);
            return nearest(blockX, blockY, blockZ, shift);
        }

        private void load(int group, int x, int y, int z) {
            groupX[group] = x;
            groupY[group] = y;
            groupZ[group] = z;
            Holder<Biome> first = quart(x, y + 1, z);
            // Upper and lower quart of a column one after another: they share the noises that do not depend on height.
            boolean same = first == quart(x, y, z)
                    && first == quart(x + 1, y + 1, z) && first == quart(x + 1, y, z)
                    && first == quart(x, y + 1, z + 1) && first == quart(x, y, z + 1)
                    && first == quart(x + 1, y + 1, z + 1) && first == quart(x + 1, y, z + 1);
            if (same) {
                single[group] = first;
                state[group] = SINGLE;
                return;
            }
            if (shifts[group] == null) {
                shifts[group] = new double[24];
            }
            shifts(shifts[group], x, y, z);
            state[group] = MIXED;
        }

        private void shifts(double[] shift, int x, int y, int z) {
            for (int corner = 0; corner < 8; corner++) {
                int cornerX = x + (corner >> 2);
                int cornerY = y + (corner >> 1 & 1);
                int cornerZ = z + (corner & 1);
                long hash = LinearCongruentialGenerator.next(seed, cornerX);
                hash = LinearCongruentialGenerator.next(hash, cornerY);
                hash = LinearCongruentialGenerator.next(hash, cornerZ);
                hash = LinearCongruentialGenerator.next(hash, cornerX);
                hash = LinearCongruentialGenerator.next(hash, cornerY);
                hash = LinearCongruentialGenerator.next(hash, cornerZ);
                shift[corner * 3] = shift(hash);
                hash = LinearCongruentialGenerator.next(hash, seed);
                shift[corner * 3 + 1] = shift(hash);
                hash = LinearCongruentialGenerator.next(hash, seed);
                shift[corner * 3 + 2] = shift(hash);
            }
        }

        private static double shift(long hash) {
            return ((hash >> 24 & 1023) / 1024.0 - 0.5) * 0.9;
        }

        /** The quart whose shifted middle is nearest; sums in vanilla's order, so ties and rounding match. */
        private Holder<Biome> nearest(int blockX, int blockY, int blockZ, double[] shift) {
            double fractionX = (blockX - 2 & 3) / 4.0;
            double fractionY = (blockY - 2 & 3) / 4.0;
            double fractionZ = (blockZ - 2 & 3) / 4.0;
            int nearest = 0;
            double least = Double.POSITIVE_INFINITY;
            for (int corner = 0; corner < 8; corner++) {
                double x = fractionX - (corner >> 2) + shift[corner * 3];
                double y = fractionY - (corner >> 1 & 1) + shift[corner * 3 + 1];
                double z = fractionZ - (corner & 1) + shift[corner * 3 + 2];
                double distance = z * z + y * y + x * x;
                if (least > distance) {
                    nearest = corner;
                    least = distance;
                }
            }
            return quart((blockX - 2 >> 2) + (nearest >> 2), (blockY - 2 >> 2) + (nearest >> 1 & 1),
                    (blockZ - 2 >> 2) + (nearest & 1));
        }
    }
}
