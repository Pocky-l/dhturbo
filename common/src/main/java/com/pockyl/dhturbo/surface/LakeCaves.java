package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;

import com.pockyl.dhturbo.world.version.WorldgenApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Whether the game's carvers (caves, canyons) open the shell of a surface lake. Vanilla's lake gives up when a block of
 * its shell below the surface is not solid, and the carvers run before it: half of the lakes drawn on cave-free terrain
 * never existed (compare tool, vanilla seed 20261009: 21 of 40 built). The carvers of every chunk within 8 chunks are
 * run as the game runs them, on a chunk that holds stone only where the shell is.
 */
final class LakeCaves {
    private static final int RANGE = 8;
    private static final int CACHE_LIMIT = 20_000;

    private final NoiseBasedChunkGenerator generator;
    private final SurfaceSampler sampler;
    private final RegistryAccess registries;
    private final long seed;
    private final LevelHeightAccessor height;
    private final NoiseGeneratorSettings settings;
    private final Map<Long, Boolean> opened = new ConcurrentHashMap<>();
    private final Map<Long, List<Holder<ConfiguredWorldCarver<?>>>> carvers = new ConcurrentHashMap<>();
    /** Carvers that threw on the stand-in chunk (a mod's carver needing its own context): skipped. */
    final AtomicInteger failed = new AtomicInteger();

    LakeCaves(NoiseBasedChunkGenerator generator, SurfaceSampler sampler, RegistryAccess registries, long seed) {
        this.generator = generator;
        this.sampler = sampler;
        this.registries = registries;
        this.seed = seed;
        this.height = LevelHeightAccessor.create(sampler.minY(), sampler.maxY() - sampler.minY());
        this.settings = generator.generatorSettings().value();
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
        Map<Long, List<BlockPos>> perChunk = new java.util.HashMap<>();
        for (int[] offset : shell) {
            BlockPos pos = base.offset(offset[0], offset[1], offset[2]);
            perChunk.computeIfAbsent(TreeCalibration.pack(pos.getX() >> 4, pos.getZ() >> 4), k -> new ArrayList<>()).add(pos);
        }
        for (Map.Entry<Long, List<BlockPos>> entry : perChunk.entrySet()) {
            int chunkX = TreeCalibration.unpackX(entry.getKey());
            int chunkZ = TreeCalibration.unpackZ(entry.getKey());
            ProtoChunk chunk = WorldgenApi.protoChunk(new ChunkPos(chunkX, chunkZ), height, registries);
            BlockState stone = Blocks.STONE.defaultBlockState();
            for (BlockPos block : entry.getValue()) {
                WorldgenApi.setBlock(chunk, block, stone, 0);
            }
            runCarvers(chunk, chunkX, chunkZ);
            for (BlockPos block : entry.getValue()) {
                if (!chunk.getBlockState(block).is(Blocks.STONE)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code NoiseBasedChunkGenerator.applyCarvers} without the chunk's noise: the aquifer is the disabled one. */
    private void runCarvers(ProtoChunk chunk, int chunkX, int chunkZ) {
        Aquifer aquifer = Aquifer.createDisabled((x, y, z) -> new Aquifer.FluidStatus(settings.seaLevel(), settings.defaultFluid()));
        CarvingContext context = new CarvingContext(generator, registries, height, null, sampler.randomState(),
                settings.surfaceRule());
        CarvingMask mask = new CarvingMask(sampler.maxY() - sampler.minY(), sampler.minY());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        for (int dx = -RANGE; dx <= RANGE; dx++) {
            for (int dz = -RANGE; dz <= RANGE; dz++) {
                int fromX = chunkX + dx;
                int fromZ = chunkZ + dz;
                ChunkPos from = new ChunkPos(fromX, fromZ);
                int index = 0;
                for (Holder<ConfiguredWorldCarver<?>> holder : carversOf(fromX, fromZ)) {
                    ConfiguredWorldCarver<?> carver = holder.value();
                    random.setLargeFeatureSeed(seed + index, fromX, fromZ);
                    if (carver.isStartChunk(random)) {
                        try {
                            carver.carve(context, chunk, block -> sampler.biome(block.getX(), block.getY(), block.getZ()),
                                    random, aquifer, from, mask);
                        } catch (RuntimeException e) {
                            if (failed.getAndIncrement() == 0) {
                                com.pockyl.dhturbo.DhTurbo.LOGGER.warn("A carver failed on the lake check chunk", e);
                            }
                        }
                    }
                    index++;
                }
            }
        }
    }

    /** The carvers of the biome a chunk's carving uses: the one at its corner, at y 0 (as {@code carverBiome}). */
    private List<Holder<ConfiguredWorldCarver<?>>> carversOf(int chunkX, int chunkZ) {
        long key = TreeCalibration.pack(chunkX, chunkZ);
        List<Holder<ConfiguredWorldCarver<?>>> list = carvers.get(key);
        if (list == null) {
            BiomeGenerationSettings biome = generator.getBiomeGenerationSettings(sampler.noiseBiome(
                    QuartPos.fromBlock(chunkX << 4), 0, QuartPos.fromBlock(chunkZ << 4)));
            list = new ArrayList<>();
            WorldgenApi.airCarvers(biome).forEach(list::add);
            if (carvers.size() > CACHE_LIMIT) {
                carvers.clear();
            }
            carvers.put(key, list);
        }
        return list;
    }
}
