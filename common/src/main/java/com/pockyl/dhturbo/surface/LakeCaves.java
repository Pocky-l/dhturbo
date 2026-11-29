package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.CarverOutput;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

import com.pockyl.dhturbo.world.version.WorldgenApi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Whether the game's carvers (caves, canyons) open the shell of a surface lake. Vanilla's lake gives up when a block of
 * its shell below the surface is not solid, and the carvers run before it: half of the lakes drawn on cave-free terrain
 * never existed (compare tool, vanilla seed 20261009 on 1.21.1: 21 of 40 built). The carvers of every chunk within 8
 * chunks are run as the game runs them ({@code NoiseBasedChunkGenerator.generateCarvers}).
 * <p>
 * 26.3: carvers only mark what they carve ({@link CarverOutput}); the marks are read here, no chunk is needed. Other
 * lines carve a stand-in chunk instead.
 */
final class LakeCaves {
    private static final int RANGE = 8;
    private static final int CACHE_LIMIT = 20_000;

    private final NoiseBasedChunkGenerator generator;
    private final SurfaceSampler sampler;
    private final long seed;
    private final WorldGenerationContext context;
    private final Map<Long, Boolean> opened = new ConcurrentHashMap<>();
    private final Map<Long, List<Holder<WorldCarver>>> carvers = new ConcurrentHashMap<>();
    /** Carvers that threw (a mod's carver needing more than vanilla's context): skipped. */
    final AtomicInteger failed = new AtomicInteger();

    LakeCaves(NoiseBasedChunkGenerator generator, SurfaceSampler sampler, net.minecraft.core.RegistryAccess registries,
              long seed) {
        this.generator = generator;
        this.sampler = sampler;
        this.seed = seed;
        this.context = new WorldGenerationContext(generator,
                LevelHeightAccessor.create(sampler.minY(), sampler.maxY() - sampler.minY()));
    }

    /**
     * @param base   the lake's lowest corner (its origin 4 blocks down)
     * @param shell  shell blocks below the lake's surface, as offsets {x, y, z} from {@code base}
     */
    boolean opens(BlockPos base, List<int[]> shell) {
        long key = base.asLong();
        Boolean known = opened.get(key);
        if (known != null) {
            return known;
        }
        boolean open = carve(base, shell);
        if (opened.size() > CACHE_LIMIT) {
            opened.clear();
        }
        opened.put(key, open);
        return open;
    }

    private boolean carve(BlockPos base, List<int[]> shell) {
        Map<Long, LongSet> perChunk = new HashMap<>();
        for (int[] offset : shell) {
            BlockPos pos = base.offset(offset[0], offset[1], offset[2]);
            perChunk.computeIfAbsent(TreeCalibration.pack(pos.getX() >> 4, pos.getZ() >> 4), k -> new LongOpenHashSet())
                    .add(BlockPos.asLong(pos.getX() & 15, pos.getY(), pos.getZ() & 15));
        }
        for (Map.Entry<Long, LongSet> entry : perChunk.entrySet()) {
            if (runCarvers(TreeCalibration.unpackX(entry.getKey()), TreeCalibration.unpackZ(entry.getKey()), entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** Whether a carver started within range carves one of the chunk's shell blocks (local x, z). */
    private boolean runCarvers(int chunkX, int chunkZ, LongSet shell) {
        boolean[] hit = new boolean[1];
        int minY = context.getMinGenY() + 1;
        int maxY = context.getMinGenY() + context.getGenDepth() - 1 - 7;
        CarverOutput output = new CarverOutput() {
            @Override
            public void carve(int x, int y, int z) {
                if (shell.contains(BlockPos.asLong(x, y, z))) {
                    hit[0] = true;
                }
            }

            @Override
            public int minY() {
                return minY;
            }

            @Override
            public int maxY() {
                return maxY;
            }
        };
        ChunkPos chunk = new ChunkPos(chunkX, chunkZ);
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        for (int dx = -RANGE; dx <= RANGE; dx++) {
            for (int dz = -RANGE; dz <= RANGE; dz++) {
                int fromX = chunkX + dx;
                int fromZ = chunkZ + dz;
                ChunkPos from = new ChunkPos(fromX, fromZ);
                int index = 0;
                for (Holder<WorldCarver> holder : carversOf(fromX, fromZ)) {
                    WorldCarver carver = holder.value();
                    random.setLargeFeatureSeed(seed + index, fromX, fromZ);
                    if (carver.isStartChunk(random)) {
                        try {
                            carver.carve(context, random, chunk, from, output);
                        } catch (RuntimeException e) {
                            if (failed.getAndIncrement() == 0) {
                                com.pockyl.dhturbo.DhTurbo.LOGGER.warn("A carver failed on the lake check", e);
                            }
                        }
                        if (hit[0]) {
                            return true;
                        }
                    }
                    index++;
                }
            }
        }
        return false;
    }

    /** The carvers of the biome a chunk's carving uses: the one at its corner, at y 0 (as {@code carverBiome}). */
    private List<Holder<WorldCarver>> carversOf(int chunkX, int chunkZ) {
        long key = TreeCalibration.pack(chunkX, chunkZ);
        List<Holder<WorldCarver>> list = carvers.get(key);
        if (list == null) {
            list = new ArrayList<>();
            WorldgenApi.airCarvers(generator.getBiomeGenerationSettings(sampler.noiseBiome(
                    QuartPos.fromBlock(chunkX << 4), 0, QuartPos.fromBlock(chunkZ << 4)))).forEach(list::add);
            if (carvers.size() > CACHE_LIMIT) {
                carvers.clear();
            }
            carvers.put(key, list);
        }
        return list;
    }
}
