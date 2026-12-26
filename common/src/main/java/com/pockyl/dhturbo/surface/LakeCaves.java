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

import com.pockyl.dhturbo.compat.StreamsReflowing;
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
    /**
     * The different carver lists of the world's biomes. Vanilla's biomes all have the same one, so no biome has to be
     * looked up; with several, it only matters in chunks where one of their carvers starts.
     */
    private final List<List<Holder<ConfiguredWorldCarver<?>>>> carverLists;
    /** Per place in a carver list: the two factors {@code setLargeFeatureSeed} draws from the world seed. */
    private final long[] seedFactorsX;
    private final long[] seedFactorsZ;
    /** Carvers that threw on the stand-in chunk (a mod's carver needing its own context): skipped. */
    final AtomicInteger failed = new AtomicInteger();

    LakeCaves(NoiseBasedChunkGenerator generator, SurfaceSampler sampler, RegistryAccess registries, long seed) {
        this.generator = generator;
        this.sampler = sampler;
        this.registries = registries;
        this.seed = seed;
        this.height = LevelHeightAccessor.create(sampler.minY(), sampler.maxY() - sampler.minY());
        this.settings = generator.generatorSettings().value();
        this.carverLists = generator.getBiomeSource().possibleBiomes().stream()
                .map(biome -> airCarvers(generator.getBiomeGenerationSettings(biome))).distinct().toList();
        int longest = carverLists.stream().mapToInt(List::size).max().orElse(0);
        this.seedFactorsX = new long[longest];
        this.seedFactorsZ = new long[longest];
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        for (int index = 0; index < longest; index++) {
            random.setSeed(seed + index);
            seedFactorsX[index] = random.nextLong();
            seedFactorsZ[index] = random.nextLong();
        }
    }

    private static List<Holder<ConfiguredWorldCarver<?>>> airCarvers(BiomeGenerationSettings biome) {
        List<Holder<ConfiguredWorldCarver<?>>> list = new ArrayList<>();
        WorldgenApi.airCarvers(biome).forEach(list::add);
        return list;
    }

    /** {@code WorldgenRandom.setLargeFeatureSeed(seed + index, chunkX, chunkZ)}. */
    private void seedCarver(WorldgenRandom random, int index, int chunkX, int chunkZ) {
        random.setSeed(chunkX * seedFactorsX[index] ^ chunkZ * seedFactorsZ[index] ^ seed + index);
    }

    /**
     * @param base   the lake's lowest corner (its origin 4 blocks down)
     * @param shell  shell blocks below the lake's surface, as offsets {x, y, z} from {@code base}
     */
    boolean opens(BlockPos base, List<int[]> shell) {
        if (StreamsReflowing.INSTALLED) {
            return false;
        }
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
                if (height.isOutsideBuildHeight(block)) {
                    // Outside the world the chunk cannot hold the shell's stone.
                    return true;
                }
                // Into the section: the chunk would compute heightmaps nobody reads.
                chunk.getSection(chunk.getSectionIndex(block.getY()))
                        .setBlockState(block.getX() & 15, block.getY() & 15, block.getZ() & 15, stone, false);
            }
            if (opened(chunk, chunkX, chunkZ, entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code NoiseBasedChunkGenerator.applyCarvers} without the chunk's noise (the aquifer is the disabled one), until a
     * carver takes one of the shell's blocks.
     */
    private boolean opened(ProtoChunk chunk, int chunkX, int chunkZ, List<BlockPos> shell) {
        Aquifer aquifer = Aquifer.createDisabled((x, y, z) -> new Aquifer.FluidStatus(settings.seaLevel(), settings.defaultFluid()));
        CarvingContext context = new CarvingContext(generator, registries, height, null, sampler.randomState(),
                settings.surfaceRule());
        CarvingMask mask = new CarvingMask(sampler.maxY() - sampler.minY(), sampler.minY());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        for (int dx = -RANGE; dx <= RANGE; dx++) {
            for (int dz = -RANGE; dz <= RANGE; dz++) {
                int fromX = chunkX + dx;
                int fromZ = chunkZ + dz;
                List<Holder<ConfiguredWorldCarver<?>>> carversHere = startingCarvers(random, fromX, fromZ);
                for (int index = 0; index < carversHere.size(); index++) {
                    ConfiguredWorldCarver<?> carver = carversHere.get(index).value();
                    seedCarver(random, index, fromX, fromZ);
                    if (!carver.isStartChunk(random)) {
                        continue;
                    }
                    try {
                        carver.carve(context, chunk, block -> sampler.biome(block.getX(), block.getY(), block.getZ()),
                                random, aquifer, new ChunkPos(fromX, fromZ), mask);
                    } catch (RuntimeException e) {
                        if (failed.getAndIncrement() == 0) {
                            com.pockyl.dhturbo.DhTurbo.LOGGER.warn("A carver failed on the lake check chunk", e);
                        }
                    }
                    for (BlockPos block : shell) {
                        if (!chunk.getBlockState(block).is(Blocks.STONE)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** The carvers of a chunk, or none when no carver of any biome starts there. */
    private List<Holder<ConfiguredWorldCarver<?>>> startingCarvers(WorldgenRandom random, int chunkX, int chunkZ) {
        if (carverLists.size() == 1) {
            return carverLists.getFirst();
        }
        for (List<Holder<ConfiguredWorldCarver<?>>> list : carverLists) {
            for (int index = 0; index < list.size(); index++) {
                seedCarver(random, index, chunkX, chunkZ);
                if (list.get(index).value().isStartChunk(random)) {
                    return carversOf(chunkX, chunkZ);
                }
            }
        }
        return List.of();
    }

    /** The carvers of the biome a chunk's carving uses: the one at its corner, at y 0 (as {@code carverBiome}). */
    private List<Holder<ConfiguredWorldCarver<?>>> carversOf(int chunkX, int chunkZ) {
        long key = TreeCalibration.pack(chunkX, chunkZ);
        List<Holder<ConfiguredWorldCarver<?>>> list = carvers.get(key);
        if (list == null) {
            list = airCarvers(generator.getBiomeGenerationSettings(sampler.noiseBiome(
                    QuartPos.fromBlock(chunkX << 4), 0, QuartPos.fromBlock(chunkZ << 4))));
            if (carvers.size() > CACHE_LIMIT) {
                carvers.clear();
            }
            carvers.put(key, list);
        }
        return list;
    }
}
