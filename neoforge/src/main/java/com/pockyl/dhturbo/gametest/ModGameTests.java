package com.pockyl.dhturbo.gametest;

import it.unimi.dsi.fastutil.ints.Int2ObjectRBTreeMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectSortedMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.MiscOverworldFeatures;
import net.minecraft.data.worldgen.features.OreFeatures;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.data.worldgen.placement.PlacementUtils;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.DiskConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedBlockStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import com.pockyl.dhturbo.Config;
import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.OldConfig;
import com.pockyl.dhturbo.bench.SurfaceBenchmark;
import com.pockyl.dhturbo.dh.ExactGate;
import com.pockyl.dhturbo.dh.HeapPressure;
import com.pockyl.dhturbo.dh.HorizonFill;
import com.pockyl.dhturbo.dh.WorkerPool;
import com.pockyl.dhturbo.dh.LoadGovernor;
import com.pockyl.dhturbo.dh.TileGate;
import com.pockyl.dhturbo.dh.TurboActivity;
import com.pockyl.dhturbo.network.WorldgenSharing;
import com.pockyl.dhturbo.surface.BiomeLook;
import com.pockyl.dhturbo.surface.ChunkTagReader;
import com.pockyl.dhturbo.surface.ColumnBuilder;
import com.pockyl.dhturbo.surface.ExactChunks;
import com.pockyl.dhturbo.surface.FakeTrees;
import com.pockyl.dhturbo.surface.GroundCover;
import com.pockyl.dhturbo.surface.NoiseWiring;
import com.pockyl.dhturbo.surface.ProfileTerrain;
import com.pockyl.dhturbo.surface.RealLakes;
import com.pockyl.dhturbo.surface.RealStructures;
import com.pockyl.dhturbo.surface.RealTrees;
import com.pockyl.dhturbo.surface.SavedChunks;
import com.pockyl.dhturbo.surface.StructurePrefetch;
import com.pockyl.dhturbo.surface.SurfaceDetail;
import com.pockyl.dhturbo.surface.SurfaceSampler;
import com.pockyl.dhturbo.surface.SurfaceTile;
import com.pockyl.dhturbo.surface.TerrainCheck;
import com.pockyl.dhturbo.surface.VanillaSurface;
import com.pockyl.dhturbo.surface.VirtualLevels;
import com.pockyl.dhturbo.surface.noise.BiomeIndex;
import com.pockyl.dhturbo.surface.noise.DensityCompiler;
import com.pockyl.dhturbo.surface.noise.Node;
import com.pockyl.dhturbo.world.LevelGenInfo;
import com.pockyl.dhturbo.world.TerrainSupport;
import com.pockyl.dhturbo.world.WorldgenLoader;

import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntToDoubleFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * In-game tests, run headless by {@code gradlew runGameTestServer}.
 * Tests use the 1x1x1 {@code empty} structure unless they need a prepared one.
 * Set the environment variable {@code DHTURBO_BENCH=1} to also run the full surface benchmark.
 */
@GameTestHolder(DhTurbo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ModGameTests {
    private static final long SEED = 20261009L;
    private static final int PATCH_TRIES = 32;

    private ModGameTests() {
    }

    @GameTest(template = "empty")
    public static void debugLineCountsTiles(GameTestHelper helper) {
        long start = TurboActivity.started();
        helper.assertTrue(TurboActivity.debugLine().contains("1 running"), "a tile in progress shows as running");
        TurboActivity.finished(start);
        TurboActivity.started();
        TurboActivity.failed();
        String line = TurboActivity.debugLine();
        helper.assertTrue(line.startsWith("DH Turbo: ") && line.contains("0 running") && line.contains("failed"),
                "finished and failed tiles are counted: " + line);
        helper.succeed();
    }

    /**
     * The exact pass runs vanilla features on chunks that never enter the game. A vanilla region reports every block to
     * the real level, which would register beds and bells of those chunks as villager points of interest in the world.
     */
    /** The first pass covers the view with a handful of tiles, and a pass only ends when its sections are there. */
    /** The router wired again (for C2ME's compiled one) computes what the state's own one does, in every dimension. */
    @GameTest(template = "empty")
    public static void wiredRouterMatchesTheState(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        java.util.Random random = new java.util.Random(7);
        for (ResourceKey<NoiseGeneratorSettings> key : List.of(NoiseGeneratorSettings.OVERWORLD,
                NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            NoiseGeneratorSettings settings = registries.registryOrThrow(Registries.NOISE_SETTINGS).getOrThrow(key);
            RandomState state = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), SEED);
            NoiseRouter own = state.router();
            NoiseRouter wired = com.pockyl.dhturbo.surface.NoiseWiring.wire(state, settings, SEED);
            for (int n = 0; n < 200; n++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(
                        random.nextInt(20_000) - 10_000, random.nextInt(320) - 64, random.nextInt(20_000) - 10_000);
                double[] a = {own.finalDensity().compute(point), own.temperature().compute(point), own.continents().compute(point)};
                double[] b = {wired.finalDensity().compute(point), wired.temperature().compute(point), wired.continents().compute(point)};
                for (int i = 0; i < a.length; i++) {
                    if (Math.abs(a[i] - b[i]) > 1e-9) {
                        helper.fail(key.location() + " differs at " + point + ": " + a[i] + " against " + b[i]);
                        return;
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void horizonStartsCoarseEnough(GameTestHelper helper) {
        for (int diameter : new int[]{1024, 2048, 8192, 16384, 65536}) {
            int level = HorizonFill.firstLevel(diameter);
            int tilesAcross = diameter / (64 << level);
            if (tilesAcross > 6 || tilesAcross < 3) {
                helper.fail("A view of " + diameter + " blocks starts " + tilesAcross + " tiles across, at level " + level);
            } else if (HorizonFill.firstShift(level) > 2) {
                helper.fail("Previews of a view " + diameter + " blocks across start " + HorizonFill.firstShift(level)
                        + " levels coarser than wished");
            }
        }
        long settled = System.nanoTime() - 1_000_000_000L;
        if (HorizonFill.passDone(settled, false, 0, 0) || HorizonFill.passDone(settled, false, 100, 50)) {
            helper.fail("A pass ended with its sections missing");
        } else if (!HorizonFill.passDone(settled, false, 100, 95)) {
            helper.fail("A pass did not end with nearly all sections there");
        } else if (HorizonFill.passDone(System.nanoTime(), false, 100, 100)) {
            helper.fail("A pass ended before its sections could reach the tree");
        } else if (!HorizonFill.passDone(System.nanoTime() - 30_000_000_000L, false, 100, 0)
                || HorizonFill.passDone(System.nanoTime() - 30_000_000_000L, true, 100, 0)) {
            helper.fail("Stuck passes are not given up at the right time");
        }
        helper.succeed();
    }

    /** A preview tile is the real terrain without what grows and stands on it, so swapping it for the real tile moves no land. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void previewTilesShowTheRealGround(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        ColumnBuilder builder = new ColumnBuilder(overworldGenerator(registries), registries,
                helper.getLevel().dimensionType(), SEED, UnaryOperator.identity(), helper.getLevel().getStructureManager());
        for (int spacing : new int[]{4, 16}) {
            int[] real = new int[64 * 64];
            int[] preview = new int[64 * 64];
            builder.build(0, 0, spacing, 64, false, (i, j, biome, layers) -> real[i + j * 64] = ground(layers));
            builder.build(0, 0, spacing, 64, true, (i, j, biome, layers) -> preview[i + j * 64] = ground(layers));
            int same = 0;
            for (int i = 0; i < real.length; i++) {
                same += Math.abs(real[i] - preview[i]) <= 1 ? 1 : 0;
            }
            DhTurbo.LOGGER.info("Preview tiles, {}-block columns: ground within a block on {} of {} columns", spacing, same, real.length);
            if (same < real.length * 9 / 10) {
                helper.fail("Preview ground differs on " + (real.length - same) + " columns at spacing " + spacing);
            }
        }
        helper.succeed();
    }

    private static NoiseBasedChunkGenerator overworldGenerator(RegistryAccess registries) {
        Holder<NoiseGeneratorSettings> settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        return new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)), settings);
    }

    /**
     * A data pack that changes only the dimension type's bottom (GH #15) must not move the distant ground: columns are
     * handed over from the level's bottom, not the noise's.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void columnsStandOnTheLevelsBottom(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        DimensionType overworld = helper.getLevel().dimensionType();
        ColumnBuilder normal = new ColumnBuilder(overworldGenerator(registries), registries, overworld, SEED,
                UnaryOperator.identity(), null);
        int[] expected = new int[64 * 64];
        normal.build(0, 0, 16, 64, true, (i, j, biome, layers) -> expected[i + j * 64] = ground(layers) + overworld.minY());
        // Deeper and shallower than the noise (-64), same top (320).
        for (int minY : new int[]{-96, -32}) {
            DimensionType changed = new DimensionType(overworld.fixedTime(), overworld.hasSkyLight(), overworld.hasCeiling(),
                    overworld.ultraWarm(), overworld.natural(), overworld.coordinateScale(), overworld.bedWorks(),
                    overworld.respawnAnchorWorks(), minY, 320 - minY, Math.min(overworld.logicalHeight(), 320 - minY), overworld.infiniburn(),
                    overworld.effectsLocation(), overworld.ambientLight(), overworld.monsterSettings());
            ColumnBuilder builder = new ColumnBuilder(overworldGenerator(registries), registries, changed, SEED,
                    UnaryOperator.identity(), null);
            int[] wrong = new int[1];
            int[] badTop = new int[1];
            builder.build(0, 0, 16, 64, true, (i, j, biome, layers) -> {
                if (ground(layers) + minY != expected[i + j * 64]) {
                    wrong[0]++;
                }
                if (layers.get(0).bottom() != 0 || layers.get(layers.size() - 1).top() != changed.height()) {
                    badTop[0]++;
                }
            });
            if (wrong[0] > 0 || badTop[0] > 0) {
                helper.fail("Level bottom " + minY + ": " + wrong[0] + " columns at another height, " + badTop[0]
                        + " not covering the level");
                return;
            }
        }
        helper.succeed();
    }

    /** Top of the highest run of solid, non-plant ground in a column. */
    private static int ground(List<ColumnBuilder.Layer> layers) {
        int top = 0;
        for (ColumnBuilder.Layer layer : layers) {
            BlockState state = layer.state();
            if (!state.isAir() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS) && !state.is(BlockTags.REPLACEABLE)) {
                top = layer.top();
            }
        }
        return top;
    }

    @GameTest(template = "empty")
    public static void exactChunksStayOutOfTheWorld(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        helper.assertTrue(nether != null && nether.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator,
                "the nether is a noise level");
        BlockPos pos = new BlockPos(9000, 70, 9000);
        // Points of interest are saved with the world, so a failed run would fail every later one.
        if (nether.getPoiManager().getType(pos).isPresent()) {
            nether.getPoiManager().remove(pos);
        }
        ExactChunks exact = new ExactChunks(nether, (NoiseBasedChunkGenerator) nether.getChunkSource().getGenerator());
        helper.assertTrue(exact.writeForTest(pos, Blocks.BELL.defaultBlockState()), "the region accepts the block");
        // The level hands point of interest changes to the server thread, so look a few ticks later.
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(nether.getPoiManager().getType(pos).isEmpty(), "no point of interest in the real world");
            helper.succeed();
        });
    }

    /** Saved chunks are read as the game wrote them, and leave the running level alone. */
    @GameTest(template = "empty")
    public static void savedChunksKeepTheirBlocks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 2, 0));
        level.setBlock(pos, Blocks.BELL.defaultBlockState(), Block.UPDATE_ALL);
        ChunkAccess chunk = level.getChunk(pos);
        CompoundTag tag = ChunkTagReader.write(level, chunk);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        ChunkAccess read = new SavedChunks(level).decode(chunk.getPos(), tag).orElse(null);
        helper.assertTrue(read != null, "a finished chunk is read");
        helper.assertTrue(read.getBlockState(pos).is(Blocks.BELL), "the block the world saved, not the generator's");
        helper.assertTrue(read.getNoiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2).equals(
                chunk.getNoiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2)), "biomes are read too");
        helper.assertTrue(read.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX() & 15, pos.getZ() & 15) >= pos.getY(),
                "heights are there for Distant Horizons");
        tag.putString("Status", "minecraft:carvers");
        helper.assertTrue(new SavedChunks(level).decode(chunk.getPos(), tag).isEmpty(), "an unfinished chunk is not");
        helper.succeed();
    }

    /** A region file lists its chunks in its first 4 KiB, and a missing file holds none. */
    @GameTest(template = "empty")
    public static void regionHeadersListTheirChunks(GameTestHelper helper) {
        Path file = null;
        try {
            file = Files.createTempFile("dhturbo", ".mca");
            ByteBuffer header = ByteBuffer.allocate(4096);
            header.putInt(4 * (3 + 2 * 32), 0x00000201);
            Files.write(file, header.array());
            BitSet chunks = SavedChunks.header(file);
            helper.assertTrue(chunks.cardinality() == 1 && chunks.get(3 + 2 * 32), "chunk 3 2 of the region: " + chunks);
            Files.delete(file);
            helper.assertTrue(SavedChunks.header(file).isEmpty(), "no file, no chunks");
        } catch (IOException e) {
            helper.fail(e.toString());
        }
        helper.succeed();
    }

    /** The exact pass waits for a busy server and for players on the move, then carries on by itself. */
    @GameTest(template = "empty")
    public static void exactPassKeepsOutOfTheWay(GameTestHelper helper) {
        long second = 1_000_000_000L;
        ExactGate gate = new ExactGate();
        List<int[]> here = List.<int[]>of(new int[]{0, 0});
        helper.assertTrue(gate.hold(10, here, second) == null, "a first look at a quiet server");
        helper.assertTrue(gate.hold(10, List.<int[]>of(new int[]{3, 0}), 2 * second) == null, "walking does not matter");
        helper.assertTrue(ExactGate.SERVER_BUSY.equals(gate.hold(45, List.<int[]>of(new int[]{3, 0}), 3 * second)),
                "a slow tick stops the pass");
        helper.assertTrue(ExactGate.PLAYER_MOVING.equals(gate.hold(10, List.<int[]>of(new int[]{40, 0}), 4 * second)),
                "flying stops the pass");
        helper.assertTrue(ExactGate.PLAYER_MOVING.equals(gate.hold(10, List.<int[]>of(new int[]{40, 0}), 6 * second)),
                "it waits until the player has settled");
        helper.assertTrue(gate.hold(10, List.<int[]>of(new int[]{40, 0}), 8 * second) == null, "then it goes on");
        helper.assertTrue(gate.hold(10, List.<int[]>of(new int[]{4000, 0}, new int[]{0, 0}), 9 * second) == null,
                "a player joining far away is no movement");
        helper.succeed();
    }

    /** A radius covers a circle of batches, not the square around it, and a small radius stays small. */
    @GameTest(template = "empty")
    public static void exactRadiusIsACircle(GameTestHelper helper) {
        helper.assertTrue(ExactGate.reaches(4, 4, 0, 0, 8, 1), "the batch of the player");
        helper.assertFalse(ExactGate.reaches(4, 4, 1, 1, 8, 1), "radius 1 does not reach the next batch");
        helper.assertTrue(ExactGate.reaches(-1, -1, -1, -1, 8, 1), "negative coordinates");
        helper.assertTrue(ExactGate.reaches(4, 4, 2, 0, 8, 12), "12 chunks reach a batch 12 chunks along the axis");
        helper.assertFalse(ExactGate.reaches(4, 4, 2, 2, 8, 12), "but not the corner of that square");
        helper.succeed();
    }

    /** With fewer workers allowed anyway, cutting down starts from those: from 8 to 4 would change nothing at a cap of 4. */
    @GameTest(template = "empty")
    public static void governorCutsBelowTheCap(GameTestHelper helper) {
        LoadGovernor governor = new LoadGovernor(8);
        LoadGovernor.Signal frame = governor.signal(22);
        governor.cap(4);
        int updates = 0;
        while (governor.limit() == 8 && updates++ < 20) {
            frame.measured(40);
            governor.update();
        }
        helper.assertTrue(governor.limit() == 2, "from the 4 allowed to 2, not to " + governor.limit());
        helper.succeed();
    }

    /** Tiles that still wait when the workers are closed are made by the last of those, not lost, even after a broken one. */
    @GameTest(template = "empty")
    public static void waitingTilesAreMadeAfterClosing(GameTestHelper helper) {
        ForkJoinPool pool = new ForkJoinPool(2);
        TileGate gate = new TileGate(pool, () -> 1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicInteger made = new AtomicInteger();
        for (int i = 0; i < 6; i++) {
            int tile = i;
            gate.execute(() -> {
                try {
                    closed.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                made.incrementAndGet();
                if (tile == 2) {
                    throw new IllegalStateException("a broken tile");
                }
            });
        }
        try {
            // The other worker has put the rest aside by the time it is idle.
            while (pool.getQueuedSubmissionCount() > 0 || pool.getActiveThreadCount() > 1) {
                Thread.sleep(5);
            }
            pool.shutdown();
            closed.countDown();
            helper.assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS), "The workers never ended");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        helper.assertTrue(made.get() == 6 && gate.running() == 0, made.get() + " of 6 tiles, still running " + gate.running());
        helper.succeed();
    }

    /** Threads of a closed world end, or they keep its generator in memory; the next world gets new ones. */
    @GameTest(template = "empty")
    public static void closedWorldsThreadsEnd(GameTestHelper helper) {
        Thread old = WorkerPool.get().submit(Thread::currentThread).join();
        WorkerPool.retire();
        Thread fresh = WorkerPool.get().submit(Thread::currentThread).join();
        helper.assertTrue(fresh != old, "a new thread for the next world");
        helper.succeedWhen(() -> helper.assertFalse(old.isAlive(), "the old thread is still there"));
    }

    /** A fill counts while its tree is in use, and every fill ends once. */
    @GameTest(template = "empty")
    public static void fillsEndOnTheirOwn(GameTestHelper helper) {
        HorizonFill.Fill first = HorizonFill.start();
        HorizonFill.Fill second = HorizonFill.start();
        first.covered();
        helper.assertTrue(HorizonFill.filling() && !HorizonFill.sharpening(), "one of them has no view yet");
        second.end();
        helper.assertTrue(HorizonFill.filling() && HorizonFill.sharpening(), "the other one only gets finer");
        first.end();
        first.end();
        helper.assertFalse(HorizonFill.filling() || HorizonFill.sharpening(), "all done");
        helper.succeed();
    }

    /** Uploads get a fifth of the time that passed, whatever the frame rate, and never more than Distant Horizons wanted. */
    @GameTest(template = "empty")
    public static void uploadsLeaveTimeForTheFrame(GameTestHelper helper) {
        long milli = 1_000_000L;
        helper.assertTrue(HorizonFill.uploadShare(8 * milli, 10 * milli) == 2 * milli, "a fifth of the time");
        helper.assertTrue(HorizonFill.uploadShare(8 * milli, 100 * milli) == 4 * milli, "a long frame is not made longer");
        helper.assertTrue(HorizonFill.uploadShare(8 * milli, 0) == milli / 2, "always some progress");
        helper.assertTrue(HorizonFill.uploadShare(milli, 100 * milli) == milli, "never more than wanted");
        helper.assertTrue(HorizonFill.uploadShare(500 * milli, milli) == 500 * milli, "nobody watches: all at once");
        helper.succeed();
    }

    /** Chunks the game loads anyway are left to it, those at the rim of the view are not: they lack their features. */
    @GameTest(template = "empty")
    public static void exactPassLeavesTheViewToTheGame(GameTestHelper helper) {
        helper.assertTrue(ExactGate.inView(-3, 5, -3, 5, 6), "the player's own chunk");
        helper.assertTrue(ExactGate.inView(0, 0, 5, 0, 6), "inside the view");
        helper.assertFalse(ExactGate.inView(0, 0, 6, 0, 6), "the rim");
        helper.assertFalse(ExactGate.inView(0, 0, 5, 5, 6), "the corner of the square");
        helper.succeed();
    }

    /** A server with Distant Horizons sends distant terrain, so it has no reason to hand out the seed. */
    @GameTest(template = "empty")
    public static void seedStaysOnServersWithDistantHorizons(GameTestHelper helper) {
        boolean configured = Config.SHARE_WORLDGEN.get();
        try {
            Config.SHARE_WORLDGEN.set(true);
            helper.assertTrue(WorldgenSharing.shares(false), "a server without Distant Horizons shares");
            helper.assertFalse(WorldgenSharing.shares(true), "a server with Distant Horizons does not");
            Config.SHARE_WORLDGEN.set(false);
            helper.assertFalse(WorldgenSharing.shares(false), "the config still decides");
        } finally {
            Config.SHARE_WORLDGEN.set(configured);
        }
        helper.succeed();
    }

    /**
     * An excluded dimension goes to Distant Horizons' own generator, and so do DH Turbo's hooks into DH: they act only in
     * dimensions it draws (with DH, {@code DhIntegration.draws} adds DH's own settings to this check).
     */
    @GameTest(template = "empty")
    public static void excludedDimensionsGoToDistantHorizons(GameTestHelper helper) {
        List<? extends String> configured = Config.EXCLUDED_DIMENSIONS.get();
        String overworld = Level.OVERWORLD.location().toString();
        String nether = Level.NETHER.location().toString();
        String end = Level.END.location().toString();
        try {
            Config.EXCLUDED_DIMENSIONS.set(List.of(end));
            helper.assertTrue(Config.generates(Level.OVERWORLD), "the overworld is still generated");
            helper.assertFalse(Config.generates(Level.END), "an excluded dimension is left to Distant Horizons");
            // As a level load with Distant Horizons does: our generator is registered in all three, the nether is
            // then left to DH (terrain it cannot read).
            HorizonFill.generates(overworld);
            HorizonFill.generates(nether);
            HorizonFill.generates(end);
            HorizonFill.leftToDh(nether);
            helper.assertTrue(HorizonFill.applies(overworld), "the hooks act in the overworld");
            helper.assertFalse(HorizonFill.applies(end), "the hooks stay out of an excluded dimension");
            helper.assertFalse(HorizonFill.applies(nether), "the hooks stay out of a dimension left to Distant Horizons");
        } finally {
            Config.EXCLUDED_DIMENSIONS.set(configured);
            HorizonFill.leftToDh(overworld);
            HorizonFill.leftToDh(end);
        }
        helper.succeed();
    }

    /**
     * A level is drawn only when this mod reads its terrain right: checked against the level's own generator. A sampler
     * of other noise settings (here amplified terrain against the normal overworld, as a terrain mod the noise settings
     * do not describe would look) fails the check, generators other than noise ones are not read at all, and the F3
     * line names the levels left to Distant Horizons.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void unreadableTerrainIsLeftToDistantHorizons(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> overworld = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        Holder<NoiseGeneratorSettings> amplified = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.AMPLIFIED);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        NoiseBasedChunkGenerator real = new NoiseBasedChunkGenerator(biomes, overworld);
        RandomState realState = RandomState.create(overworld.value(), registries.lookupOrThrow(Registries.NOISE), SEED);
        LevelHeightAccessor heights = LevelHeightAccessor.create(-64, 384);
        long start = System.nanoTime();
        TerrainCheck.Result same = TerrainCheck.run(new SurfaceSampler(registries, overworld.value(), biomes, SEED), null,
                real, realState, heights, SEED);
        long millis = (System.nanoTime() - start) / 1_000_000;
        TerrainCheck.Result other = TerrainCheck.run(new SurfaceSampler(registries, amplified.value(), biomes, SEED), null,
                real, realState, heights, SEED);
        DhTurbo.LOGGER.info("Terrain check: same settings {}/{} ({} ms), amplified {}/{}", same.agreeing(), same.compared(),
                millis, other.agreeing(), other.compared());
        helper.assertTrue(same.passed(), "the overworld's own terrain is read right: " + same);
        helper.assertFalse(other.passed(), "terrain the sampler does not read right is detected: " + other);
        helper.assertTrue(other.reason() != null && other.reason().contains("agree on"), "the reason gives the numbers");

        Holder<NoiseGeneratorSettings> netherSettings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.NETHER);
        MultiNoiseBiomeSource netherBiomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER));
        SurfaceSampler netherSampler = new SurfaceSampler(registries, netherSettings.value(), netherBiomes, SEED);
        TerrainCheck.Result nether = TerrainCheck.run(netherSampler, new ProfileTerrain(netherSampler),
                new NoiseBasedChunkGenerator(netherBiomes, netherSettings),
                RandomState.create(netherSettings.value(), registries.lookupOrThrow(Registries.NOISE), SEED),
                LevelHeightAccessor.create(0, 256), SEED);
        helper.assertTrue(nether.passed(), "the Nether's caverns are read right: " + nether);

        FlatLevelSource flat = new FlatLevelSource(FlatLevelGeneratorSettings.getDefault(registries.lookupOrThrow(Registries.BIOME),
                registries.lookupOrThrow(Registries.STRUCTURE_SET), registries.lookupOrThrow(Registries.PLACED_FEATURE)));
        helper.assertTrue(TerrainCheck.unreadable(flat) != null, "a flat world's generator is not read");
        helper.assertTrue(TerrainCheck.unreadable(real) == null, "a noise generator is read");

        TerrainSupport.leftToDistantHorizons(Level.END, "test");
        try {
            String line = TurboActivity.debugLine();
            helper.assertTrue(line.contains("DH draws minecraft:the_end"), "the F3 line names the level: " + line);
        } finally {
            TerrainSupport.drawnByUs(Level.END);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void modLoads(GameTestHelper helper) {
        helper.succeed();
    }

    /** On vanilla cell corners the cave-free surface must match real generation except where caves open up. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void surfaceMatchesVanilla(GameTestHelper helper) {
        SurfaceBenchmark benchmark = overworldBenchmark(helper.getLevel().registryAccess());
        Random random = new Random(42);
        int[] errors = new int[300];
        int hint = benchmark.fast().seaLevel();
        for (int i = 0; i < errors.length; i++) {
            int x = (random.nextInt(100_000) - 50_000) & ~3;
            int z = (random.nextInt(100_000) - 50_000) & ~3;
            int height = benchmark.fast().surfaceHeight(x, z, hint);
            errors[i] = Math.abs(height - benchmark.vanillaHeight(x, z));
        }
        SurfaceBenchmark.Accuracy accuracy = SurfaceBenchmark.accuracy(errors);
        DhTurbo.LOGGER.info("Surface vs vanilla on cell corners: {}", accuracy);
        if (accuracy.withinTwo() < 0.85) {
            helper.fail("Surface too far from vanilla: " + accuracy);
        }
        helper.succeed();
    }

    /** Vanilla tree features must run on the virtual level without failing and produce trees in a forest. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void realTreesGrowInForests(GameTestHelper helper) {
        realTreesGrowIn(helper, BiomeTags.IS_FOREST, 7);
    }

    /**
     * Jungles place several trees per chunk, often on the same spot: the second one must not grow inside the first
     * one's trunk (no logs, then vanilla's cocoa decorator crashes).
     */
    /**
     * Features that throw on the virtual level are caught inside their own placement (other mods wrapping placement,
     * like Structure Essentials, log every failure they see): a patch whose flower always fails gives it up after a
     * few tries, one whose flower fails now and then keeps placing it.
     */
    @GameTest(template = "empty")
    public static void failingFeaturesAreCaughtWhereTheyArePlaced(GameTestHelper helper) {
        ServerLevel server = helper.getLevel();
        Holder<Biome> plains = server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        WorldGenLevel level = VirtualLevels.flat(70, plains, SEED, server.getMinBuildHeight(), server.getHeight(),
                server.registryAccess(), server.dimensionType());
        ChunkGenerator generator = server.getChunkSource().getGenerator();
        AtomicInteger alwaysCalls = new AtomicInteger();
        PlacedFeature always = patch(new Feature<>(NoneFeatureConfiguration.CODEC) {
            @Override
            public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
                alwaysCalls.incrementAndGet();
                throw new IllegalStateException("Needs a real level");
            }
        });
        AtomicInteger sometimesCalls = new AtomicInteger();
        BlockPos[] lastPlaced = new BlockPos[1];
        PlacedFeature sometimes = patch(new Feature<>(NoneFeatureConfiguration.CODEC) {
            @Override
            public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
                if (sometimesCalls.incrementAndGet() % 2 == 0) {
                    throw new IllegalStateException("Fails here");
                }
                context.level().setBlock(context.origin(), Blocks.DANDELION.defaultBlockState(), 2);
                lastPlaced[0] = context.origin().immutable();
                return true;
            }
        });
        RandomSource random = RandomSource.create(SEED);
        int alwaysAfterFirst = -1;
        for (int i = 0; i < 10; i++) {
            BlockPos origin = new BlockPos(i * 32, 70, 0);
            always.place(level, generator, random, origin);
            sometimes.place(level, generator, random, origin);
            if (i == 0) {
                alwaysAfterFirst = alwaysCalls.get();
            }
        }
        if (alwaysAfterFirst >= PATCH_TRIES || alwaysCalls.get() != alwaysAfterFirst) {
            helper.fail("A feature that always fails was tried " + alwaysCalls.get() + " times (" + alwaysAfterFirst
                    + " in the first patch of " + PATCH_TRIES + ")");
            return;
        }
        if (sometimesCalls.get() != 10 * PATCH_TRIES || lastPlaced[0] == null
                || !level.getBlockState(lastPlaced[0]).is(Blocks.DANDELION)) {
            helper.fail("A feature that works now and then was tried " + sometimesCalls.get() + " of " + 10 * PATCH_TRIES
                    + " times or placed nothing");
            return;
        }
        if (VirtualLevels.failures(level) != alwaysAfterFirst + sometimesCalls.get() / 2 || !level.hasChunkAt(BlockPos.ZERO)) {
            helper.fail("Failures counted " + VirtualLevels.failures(level) + ", or the virtual level lacks chunks");
            return;
        }
        helper.succeed();
    }

    /**
     * Another mod's hook in front of every feature may ask for the real level (Streams Reflowing's does, GH #20): the
     * feature is then placed without the hook. One that asks for it itself, to spawn an entity, is not placed twice.
     */
    @GameTest(template = "empty")
    public static void featuresBehindHooksArePlaced(GameTestHelper helper) {
        ServerLevel server = helper.getLevel();
        Holder<Biome> plains = server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        WorldGenLevel level = VirtualLevels.flat(70, plains, SEED, server.getMinBuildHeight(), server.getHeight(),
                server.registryAccess(), server.dimensionType());
        ChunkGenerator generator = server.getChunkSource().getGenerator();
        AtomicInteger hookedCalls = new AtomicInteger();
        PlacedFeature hooked = patch(new Feature<>(NoneFeatureConfiguration.CODEC) {
            @Override
            public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
                if (hookedCalls.incrementAndGet() == 1) {
                    // Stands for the hook, which sits outside the feature.
                    context.level().getLevel();
                }
                context.level().setBlock(context.origin(), Blocks.DANDELION.defaultBlockState(), 2);
                return true;
            }
        });
        AtomicInteger spawningCalls = new AtomicInteger();
        PlacedFeature spawning = patch(new Feature<>(NoneFeatureConfiguration.CODEC) {
            @Override
            public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
                spawningCalls.incrementAndGet();
                context.level().setBlock(context.origin(), Blocks.POPPY.defaultBlockState(), 2);
                context.level().getLevel();
                return true;
            }
        });
        RandomSource random = RandomSource.create(SEED);
        hooked.place(level, generator, random, new BlockPos(0, 70, 0));
        spawning.place(level, generator, random, new BlockPos(64, 70, 0));
        if (hookedCalls.get() != PATCH_TRIES + 1 || spawningCalls.get() != PATCH_TRIES || VirtualLevels.failures(level) != 0) {
            helper.fail("Of " + PATCH_TRIES + " tries the hooked feature ran " + hookedCalls.get() + " times, the spawning one "
                    + spawningCalls.get() + ", failures " + VirtualLevels.failures(level));
            return;
        }
        helper.succeed();
    }

    /** A patch like vanilla's flower patches: tries of an inline feature around the origin. */
    private static PlacedFeature patch(Feature<NoneFeatureConfiguration> plant) {
        Holder<ConfiguredFeature<?, ?>> inline = Holder.direct(new ConfiguredFeature<>(plant, NoneFeatureConfiguration.INSTANCE));
        Holder<PlacedFeature> inner = Holder.direct(new PlacedFeature(inline, List.of()));
        Holder<ConfiguredFeature<?, ?>> patch = Holder.direct(new ConfiguredFeature<>(Feature.RANDOM_PATCH,
                new RandomPatchConfiguration(PATCH_TRIES, 7, 3, inner)));
        return new PlacedFeature(patch, List.of());
    }

    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void realTreesGrowInJungles(GameTestHelper helper) {
        realTreesGrowIn(helper, BiomeTags.IS_JUNGLE, 11);
    }

    private static void realTreesGrowIn(GameTestHelper helper, TagKey<Biome> kind, long randomSeed) {
        SurfaceBenchmark benchmark = overworldBenchmark(helper.getLevel().registryAccess());
        Random random = new Random(randomSeed);
        int found = 0;
        int treeColumns = 0;
        long failures = 0;
        // Tiles of the kind for the tree count, plus random tiles of every other kind for features that might fail.
        for (int attempt = 0; attempt < 3000 && found < 5; attempt++) {
            int x = (random.nextInt(40_000) - 20_000) & ~63;
            int z = (random.nextInt(40_000) - 20_000) & ~63;
            int y = benchmark.fast().surfaceHeight(x + 32, z + 32, benchmark.fast().seaLevel());
            boolean wanted = y > benchmark.fast().seaLevel() && benchmark.fast().biome(x + 32, y, z + 32).is(kind);
            if (!wanted && attempt % 100 != 0) {
                continue;
            }
            SurfaceBenchmark.Planted planted = benchmark.plant(x, z, 1);
            failures += planted.failures();
            if (wanted) {
                found++;
                treeColumns += planted.treeColumns();
            }
        }
        DhTurbo.LOGGER.info("Real trees in {} {} tiles: {} tree columns, {} failed features", found, kind.location(),
                treeColumns, failures);
        if (found == 0) {
            helper.fail("No " + kind.location() + " tile found to test trees in");
        } else if (failures > 0) {
            helper.fail(failures + " tree features failed on the virtual level");
        } else if (treeColumns < found * 500) {
            helper.fail("Too few trees: " + treeColumns + " columns in " + found + " tiles");
        }
        helper.succeed();
    }

    /**
     * Trees over a column stay what they are: a branch does not grow down to the ground, a bush does not join the crown
     * above it, and a column wider than a trunk shows no trunk.
     */
    @GameTest(template = "empty")
    public static void treeColumnsKeepTheirGaps(GameTestHelper helper) {
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
        Int2ObjectSortedMap<BlockState> branch = new Int2ObjectRBTreeMap<>();
        branch.put(5, log);
        branch.put(7, leaves);
        branch.put(8, leaves);
        Int2ObjectSortedMap<BlockState> bush = new Int2ObjectRBTreeMap<>();
        bush.put(0, leaves);
        bush.put(20, leaves);
        Int2ObjectSortedMap<BlockState> trunk = new Int2ObjectRBTreeMap<>();
        for (int y = 0; y < 6; y++) {
            trunk.put(y, log);
        }
        helper.assertTrue(RealTrees.canopy(branch, true).spans().equals(
                        List.of(new FakeTrees.Span(log, 5, 6), new FakeTrees.Span(leaves, 7, 9))),
                "A branch must hang in the air: " + RealTrees.canopy(branch, true));
        helper.assertTrue(RealTrees.canopy(bush, true).spans().equals(
                        List.of(new FakeTrees.Span(leaves, 0, 1), new FakeTrees.Span(leaves, 20, 21))),
                "Leaves must not fill the gap to the crown above: " + RealTrees.canopy(bush, true));
        helper.assertTrue(RealTrees.canopy(branch, false).spans().equals(List.of(new FakeTrees.Span(leaves, 7, 9))),
                "Wide columns show no wood under the crown: " + RealTrees.canopy(branch, false));
        helper.assertTrue(RealTrees.canopy(trunk, false) == null, "A wide column must not be a trunk");

        Holder<Biome> forest = helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(Biomes.FOREST);
        int crowns = 0;
        for (int spacing : new int[] {4, 8, 16}) {
            for (int n = 0; n < 4096; n++) {
                FakeTrees.Canopy canopy = FakeTrees.at(1234, (n & 63) * spacing, (n >> 6) * spacing, spacing, BiomeLook.of(forest));
                if (canopy != null) {
                    crowns++;
                    helper.assertTrue(canopy.spans().size() == 1 && canopy.spans().getFirst().from() > 0,
                            "Approximate trees on wide columns must stand off the ground: " + canopy);
                }
            }
        }
        helper.assertTrue(crowns > 1000, "Too few approximate trees: " + crowns);
        helper.succeed();
    }

    /**
     * Surface lava lakes are found, and a lake seen on a coarse tile is at the same place and height on the
     * full-detail tile (every tile asks the same terrain, so tiles agree).
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void lavaLakesAgreeAcrossDetail(GameTestHelper helper) {
        SurfaceBenchmark benchmark = overworldBenchmark(helper.getLevel().registryAccess());
        RealLakes lakes = benchmark.lakes();
        int width = SurfaceBenchmark.TILE_WIDTH;
        int spacing = RealLakes.MAX_SPACING;
        int found = 0;
        int checked = 0;
        long start = System.nanoTime();
        for (int tile = 0; tile < 6 && checked < 5; tile++) {
            int minX = tile * width * spacing;
            int minZ = -tile * width * spacing;
            RealLakes.Lake[] coarse = lakes.plan(minX, minZ, spacing, width);
            if (coarse == null) {
                continue;
            }
            for (int index = 0; index < coarse.length && checked < 5; index++) {
                RealLakes.Lake lake = coarse[index];
                if (lake == null) {
                    continue;
                }
                found++;
                int x = minX + index % width * spacing;
                int z = minZ + index / width * spacing;
                int fineX = Math.floorDiv(x, width) * width;
                int fineZ = Math.floorDiv(z, width) * width;
                RealLakes.Lake[] fine = lakes.plan(fineX, fineZ, 1, width);
                RealLakes.Lake same = fine == null ? null : fine[(x - fineX) + (z - fineZ) * width];
                if (same == null || same.top() != lake.top() || !same.fluid().equals(lake.fluid())) {
                    helper.fail("Lake at " + x + " " + z + " differs on the detailed tile: " + lake + " vs " + same);
                    return;
                }
                checked++;
            }
        }
        DhTurbo.LOGGER.info("Lava lakes: {} lake columns on coarse tiles, {} checked on detailed ones, {} ms", found,
                checked, (System.nanoTime() - start) / 1_000_000);
        for (int lakeSpacing : new int[]{1, 4, 16}) {
            long timer = System.nanoTime();
            for (int tile = 0; tile < 8; tile++) {
                lakes.plan(tile * 9_000, 5_000, lakeSpacing, width);
            }
            DhTurbo.LOGGER.info("Lava lakes: {} ms per tile with {}-block columns", (System.nanoTime() - timer) / 8e6,
                    lakeSpacing);
        }
        if (checked == 0) {
            helper.fail("No surface lake found in 6 coarse tiles");
        }
        helper.succeed();
    }

    /**
     * A lake feature without a biome filter, in every chunk of one biome: the game only tries it in chunks near that
     * biome, so the lakes must not cover the rest of the world.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void lakesWithoutBiomeFilterStayNearTheirBiome(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        ConfiguredFeature<?, ?> lava = registries.registryOrThrow(Registries.CONFIGURED_FEATURE).getOrThrow(MiscOverworldFeatures.LAKE_LAVA);
        PlacedFeature everywhere = new PlacedFeature(Holder.direct(lava),
                List.of(InSquarePlacement.spread(), PlacementUtils.HEIGHTMAP_WORLD_SURFACE));
        BiomeGenerationSettings with = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.LAKES, Holder.direct(everywhere)).build();
        var settings = registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var source = MultiNoiseBiomeSource.createFromPreset(registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        ChunkGenerator generator = new NoiseBasedChunkGenerator(source, settings) {
            @Override
            public BiomeGenerationSettings getBiomeGenerationSettings(Holder<Biome> biome) {
                return biome.is(Biomes.PLAINS) ? with : BiomeGenerationSettings.EMPTY;
            }
        };
        SurfaceSampler sampler = new SurfaceSampler(registries, settings.value(), source, SEED);
        RealLakes lakes = new RealLakes(generator, sampler, SEED, registries,
                registries.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        int width = SurfaceBenchmark.TILE_WIDTH;
        int near = 0;
        int far = 0;
        for (int tile = 0; tile < 150; tile++) {
            int minX = (tile % 15 - 7) * 600;
            int minZ = (tile / 15 - 5) * 600;
            RealLakes.Lake[] plan = lakes.plan(minX, minZ, 1, width);
            for (int index = 0; plan != null && index < plan.length; index++) {
                if (plan[index] == null) {
                    continue;
                }
                // A lake reaches 16 blocks past its chunk, which is within a chunk of its biome.
                boolean plains = false;
                for (int dx = -48; dx <= 48 && !plains; dx += 4) {
                    for (int dz = -48; dz <= 48 && !plains; dz += 4) {
                        int x = minX + index % width + dx;
                        int z = minZ + index / width + dz;
                        plains = sampler.noiseBiome(x >> 2, plan[index].top() >> 2, z >> 2).is(Biomes.PLAINS);
                    }
                }
                if (plains) {
                    near++;
                } else {
                    far++;
                }
            }
        }
        DhTurbo.LOGGER.info("Lakes without a biome filter: {} columns near their biome, {} elsewhere", near, far);
        helper.assertTrue(near > 0, "No lake near its biome");
        helper.assertTrue(far == 0, far + " lake columns far from the only biome with the lake, " + near + " near it");
        helper.succeed();
    }

    /**
     * Data packs shape the ground and grow trees in other steps than the vegetation (GH #25): disks before anything grows, trees
     * that only stand on what a disk made, and trees over a blob of granite. All of it shows up to 4-block columns, wider ones
     * still get the trees.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void dataPacksShapeDistantGround(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        var configured = registries.registryOrThrow(Registries.CONFIGURED_FEATURE);
        Holder<ConfiguredFeature<?, ?>> mud = Holder.direct(new ConfiguredFeature<>(Feature.DISK, new DiskConfiguration(
                RuleBasedBlockStateProvider.simple(Blocks.MUD), BlockPredicate.matchesTag(BlockTags.DIRT), UniformInt.of(3, 7), 2)));
        PlacedFeature mudDisks = new PlacedFeature(mud, List.of(CountPlacement.of(24), InSquarePlacement.spread(),
                PlacementUtils.HEIGHTMAP_OCEAN_FLOOR, BiomeFilter.biome()));
        PlacedFeature granite = new PlacedFeature(Holder.direct(configured.getOrThrow(OreFeatures.ORE_GRANITE)),
                List.of(CountPlacement.of(20), InSquarePlacement.spread(),
                        HeightRangePlacement.uniform(VerticalAnchor.absolute(50), VerticalAnchor.absolute(110)), BiomeFilter.biome()));
        PlacedFeature oaksOnMud = new PlacedFeature(Holder.direct(configured.getOrThrow(TreeFeatures.OAK)),
                List.of(CountPlacement.of(4), InSquarePlacement.spread(), PlacementUtils.HEIGHTMAP_WORLD_SURFACE,
                        BlockPredicateFilter.forPredicate(BlockPredicate.matchesBlocks(new BlockPos(0, -1, 0), Blocks.MUD)), BiomeFilter.biome()));
        PlacedFeature birchesOverGranite = new PlacedFeature(Holder.direct(configured.getOrThrow(TreeFeatures.BIRCH)),
                List.of(CountPlacement.of(4), InSquarePlacement.spread(), PlacementUtils.HEIGHTMAP_WORLD_SURFACE,
                        BlockPredicateFilter.forPredicate(BlockPredicate.matchesBlocks(new BlockPos(0, -7, 0), Blocks.GRANITE)), BiomeFilter.biome()));
        BiomeGenerationSettings with = new BiomeGenerationSettings.PlainBuilder()
                .addFeature(GenerationStep.Decoration.RAW_GENERATION, Holder.direct(mudDisks))
                .addFeature(GenerationStep.Decoration.LOCAL_MODIFICATIONS, Holder.direct(granite))
                .addFeature(GenerationStep.Decoration.SURFACE_STRUCTURES, Holder.direct(oaksOnMud))
                .addFeature(GenerationStep.Decoration.TOP_LAYER_MODIFICATION, Holder.direct(birchesOverGranite)).build();
        var settings = registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var source = MultiNoiseBiomeSource.createFromPreset(registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(source, settings) {
            @Override
            public BiomeGenerationSettings getBiomeGenerationSettings(Holder<Biome> biome) {
                return biome.is(BiomeTags.IS_FOREST) ? with : BiomeGenerationSettings.EMPTY;
            }
        };
        ColumnBuilder builder = new ColumnBuilder(generator, registries, helper.getLevel().dimensionType(), SEED,
                UnaryOperator.identity(), null);
        for (int spacing : new int[] {1, 4, 16}) {
            int[] seen = new int[4];
            int size = SurfaceBenchmark.TILE_WIDTH * spacing;
            for (int tile = 0; tile < (spacing == 1 ? 40 : spacing == 4 ? 6 : 2); tile++) {
                builder.build(Math.floorDiv(tile * 700, size) * size, Math.floorDiv(tile * 300, size) * size, spacing,
                        SurfaceBenchmark.TILE_WIDTH, (i, j, biome, layers) -> {
                    seen[0] += biome.is(BiomeTags.IS_FOREST) ? 1 : 0;
                    for (ColumnBuilder.Layer layer : layers) {
                        seen[1] += layer.state().is(Blocks.MUD) ? 1 : 0;
                        seen[2] += layer.state().is(Blocks.OAK_LEAVES) ? 1 : 0;
                        seen[3] += layer.state().is(Blocks.BIRCH_LEAVES) ? 1 : 0;
                    }
                });
            }
            DhTurbo.LOGGER.info("Ground of data packs at {}-block columns: {} forest columns, {} mud, {} oak leaves, {} birch leaves",
                    spacing, seen[0], seen[1], seen[2], seen[3]);
            helper.assertTrue(seen[0] > 100, "Too few forest columns at " + spacing + ": " + seen[0]);
            helper.assertTrue(seen[2] > seen[0] / 100, "Oaks on mud missing at " + spacing + "-block columns: " + seen[2]);
            // Wider columns only get the look of the trees learnt there.
            if (spacing <= 4) {
                helper.assertTrue(seen[1] > seen[0] / 2, "Mud disks missing at " + spacing + "-block columns: " + seen[1] + " of " + seen[0]);
                helper.assertTrue(seen[3] > seen[0] / 200, "Birches over granite missing at " + spacing + "-block columns: " + seen[3]);
            }
        }
        helper.succeed();
    }

    /** Disks that overlap many times over skip what they asked before: the ground must come out as from the game's own feature. */
    @GameTest(template = "empty")
    public static void disksFollowVanilla(GameTestHelper helper) {
        ServerLevel server = helper.getLevel();
        Holder<Biome> biome = server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        ChunkGenerator generator = server.getChunkSource().getGenerator();
        // Grows from the blocks beside it, so every disk changes what the next one finds.
        BlockPredicate besideStone = BlockPredicate.allOf(BlockPredicate.matchesTag(BlockTags.DIRT), BlockPredicate.anyOf(
                BlockPredicate.matchesBlocks(new BlockPos(1, 0, 0), Blocks.STONE), BlockPredicate.matchesBlocks(new BlockPos(0, -1, 2), Blocks.STONE),
                BlockPredicate.matchesBlocks(new BlockPos(0, 1, 0), Blocks.SAND)));
        List<DiskConfiguration> disks = List.of(
                new DiskConfiguration(RuleBasedBlockStateProvider.simple(Blocks.STONE), besideStone, UniformInt.of(2, 7), 3),
                new DiskConfiguration(RuleBasedBlockStateProvider.simple(Blocks.SAND), BlockPredicate.matchesBlocks(Blocks.GRASS_BLOCK),
                        UniformInt.of(0, 2), 1));
        WorldGenLevel plain = VirtualLevels.flat(80, biome, SEED, -64, 384, server.registryAccess(), server.dimensionType());
        WorldGenLevel fast = VirtualLevels.shapingGround(VirtualLevels.flat(80, biome, SEED, -64, 384, server.registryAccess(),
                server.dimensionType()), 0, 0, 64);
        for (WorldGenLevel level : List.of(plain, fast)) {
            RandomSource random = RandomSource.create(SEED);
            for (int n = 0; n < 400; n++) {
                DiskConfiguration disk = disks.get(n / 20 % 2);
                BlockPos at = new BlockPos(random.nextInt(48) + 8, 77 + random.nextInt(5), random.nextInt(48) + 8);
                new PlacedFeature(Holder.direct(new ConfiguredFeature<>(Feature.DISK, disk)), List.of()).place(level, generator, random, at);
            }
        }
        int changed = 0;
        for (BlockPos pos : BlockPos.betweenClosed(-8, 73, -8, 72, 81, 72)) {
            BlockState expected = plain.getBlockState(pos);
            helper.assertTrue(expected == fast.getBlockState(pos), "At " + pos + ": " + fast.getBlockState(pos) + " instead of " + expected);
            changed += expected.is(Blocks.STONE) && pos.getY() > 76 || expected.is(Blocks.SAND) ? 1 : 0;
        }
        helper.assertTrue(changed > 500, "The disks changed next to nothing: " + changed);
        helper.succeed();
    }

    /**
     * Structures are found and built on the virtual level without failing pieces; villages reshape the ground under
     * their houses; and the distant terrain columns carry the structures' blocks at their heights.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void structuresStandOnDistantTerrain(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(biomes, settings);
        SurfaceSampler sampler = new SurfaceSampler(registries, settings.value(), biomes, SEED);
        RealStructures structures = new RealStructures(generator, sampler, helper.getLevel().getStructureManager(), SEED,
                registries, helper.getLevel().dimensionType());
        long start = System.nanoTime();
        List<RealStructures.Built> found = structures.around(-2000, -2000, 2000, 2000);
        long failures = structures.takeFailures();
        Set<String> kinds = new HashSet<>();
        RealStructures.Built village = null;
        for (RealStructures.Built built : found) {
            kinds.add(built.name());
            if (village == null && built.name().contains("village") && built.adaptedGround()) {
                village = built;
            }
        }
        DhTurbo.LOGGER.info("Structures in 4x4 km: {} ({}), {} failed pieces, {} ms ({})", found.size(), kinds, failures,
                (System.nanoTime() - start) / 1_000_000, structures.timings());
        if (failures > 0) {
            helper.fail(failures + " structure pieces failed on the virtual level");
            return;
        }
        if (found.size() < 5 || village == null) {
            helper.fail("Too few structures or no village with adapted ground: " + kinds);
            return;
        }
        // Terrain columns over the village carry its blocks: the exact build at full detail, the coarse one on wide
        // columns (each from a fresh builder, as a tile would build them).
        int minY = sampler.minY();
        int width = SurfaceBenchmark.TILE_WIDTH;
        for (int spacing : new int[]{1, 8}) {
            ColumnBuilder builder = new ColumnBuilder(generator, registries, helper.getLevel().dimensionType(), SEED,
                    UnaryOperator.identity(), helper.getLevel().getStructureManager());
            RealStructures.Built target = same(builder.realStructures().around(village.minX(), village.minZ(),
                    village.minX() + village.sizeX() - 1, village.minZ() + village.sizeZ() - 1,
                    spacing <= RealStructures.FINE_MAX_SPACING), village);
            if (target == null) {
                helper.fail("The village was not found again at " + spacing + "-block spacing");
                return;
            }
            int tileX = Math.floorDiv(target.minX() + target.sizeX() / 2, width * spacing) * width * spacing;
            int tileZ = Math.floorDiv(target.minZ() + target.sizeZ() / 2, width * spacing) * width * spacing;
            int[] counts = new int[2];
            RealStructures.Built shown = target;
            builder.build(tileX, tileZ, spacing, width, (i, j, biome, layers) -> {
                RealStructures.Column column = RealStructures.columnFor(List.of(shown), tileX + i * spacing,
                        tileZ + j * spacing, spacing);
                if (column == null || column.top() == Integer.MIN_VALUE) {
                    return;
                }
                counts[0]++;
                int y = column.top() - 1 - minY;
                BlockState expected = null;
                for (int k = 0; k < column.states().length; k++) {
                    if (column.bottoms()[k] <= column.top() - 1 && column.tops()[k] >= column.top()) {
                        expected = column.states()[k];
                    }
                }
                for (ColumnBuilder.Layer layer : layers) {
                    if (layer.bottom() <= y && layer.top() > y && layer.state() == expected) {
                        counts[1]++;
                        return;
                    }
                }
            });
            DhTurbo.LOGGER.info("Structure columns at {}-block spacing: {} of {} show the structure's top block", spacing,
                    counts[1], counts[0]);
            if (counts[0] == 0 || counts[1] < counts[0]) {
                helper.fail("Village blocks missing from " + spacing + "-block columns: " + counts[1] + " of " + counts[0]);
                return;
            }
        }
        helper.succeed();
    }

    /** The structure of the list with the same name and start chunk, or null. */
    private static RealStructures.Built same(List<RealStructures.Built> list, RealStructures.Built structure) {
        for (RealStructures.Built built : list) {
            if (built.name().equals(structure.name()) && built.startChunk().equals(structure.startChunk())) {
                return built;
            }
        }
        return null;
    }

    private static RealStructures overworldStructures(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        return new RealStructures(new NoiseBasedChunkGenerator(biomes, settings),
                new SurfaceSampler(registries, settings.value(), biomes, SEED), helper.getLevel().getStructureManager(),
                SEED, registries, helper.getLevel().dimensionType());
    }

    /**
     * The coarse builds wide tiles use stand where the exact ones do: same structures and boxes, and on every 4th
     * column (what a 4-block tile samples) the same top within 2 blocks almost everywhere.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void coarseStructuresFollowExactOnes(GameTestHelper helper) {
        List<RealStructures.Built> exact = overworldStructures(helper).around(-1500, -1500, 1500, 1500, true);
        List<RealStructures.Built> coarse = overworldStructures(helper).around(-1500, -1500, 1500, 1500, false);
        int columns = 0;
        int close = 0;
        for (RealStructures.Built built : exact) {
            RealStructures.Built rough = same(coarse, built);
            if (rough == null || !rough.box().equals(built.box())) {
                helper.fail("Coarse build differs from the exact one: " + built.name() + " at " + built.box());
                return;
            }
            for (int x = Math.floorDiv(built.minX() + 3, 4) * 4; x < built.minX() + built.sizeX(); x += 4) {
                for (int z = Math.floorDiv(built.minZ() + 3, 4) * 4; z < built.minZ() + built.sizeZ(); z += 4) {
                    RealStructures.Column fine = built.columnAt(x, z);
                    RealStructures.Column wide = rough.columnAt(x, z);
                    if (fine == null || fine.top() == Integer.MIN_VALUE) {
                        continue;
                    }
                    columns++;
                    if (wide != null && Math.abs(wide.top() - fine.top()) <= 2) {
                        close++;
                    }
                }
            }
        }
        DhTurbo.LOGGER.info("Coarse structures: {} of {} sampled columns within 2 blocks of the exact build ({} structures)",
                close, columns, exact.size());
        if (exact.size() != coarse.size() || columns == 0 || close < columns * 0.85) {
            helper.fail("Coarse builds stray from the exact ones: " + close + " of " + columns + " columns, "
                    + coarse.size() + " vs " + exact.size() + " structures");
            return;
        }
        helper.succeed();
    }

    /** While the workers are idle, the structures around a player are found and built before any tile asks. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void structuresPreparedWhileIdle(GameTestHelper helper) {
        RealStructures structures = overworldStructures(helper);
        RealStructures.Built village = null;
        for (RealStructures.Built built : overworldStructures(helper).around(-2000, -2000, 2000, 2000, false)) {
            if (village == null && built.name().contains("village")) {
                village = built;
            }
        }
        if (village == null) {
            helper.fail("No village to prepare");
            return;
        }
        int x = village.minX() + village.sizeX() / 2;
        int z = village.minZ() + village.sizeZ() / 2;
        int areaX = Math.floorDiv(x, 256) * 256;
        int areaZ = Math.floorDiv(z, 256) * 256;
        if (structures.prepared(areaX, areaZ, areaX + 255, areaZ + 255)) {
            helper.fail("Structures were prepared before the prefetch started");
            return;
        }
        ForkJoinPool idleWorkers = new ForkJoinPool(2);
        StructurePrefetch prefetch = new StructurePrefetch(structures, () -> List.of(new int[]{x, z}), idleWorkers);
        helper.onEachTick(() -> {
            // Distant Horizons is asking for tiles: prefetching only runs then.
            prefetch.requested(0, 1);
            if (structures.prepared(areaX, areaZ, areaX + 255, areaZ + 255)) {
                prefetch.close();
                idleWorkers.shutdown();
                helper.succeed();
            }
        });
    }

    /**
     * The Nether is built from whole column profiles: bedrock floor and roof, a lava sea, open caverns between, the
     * biomes' blocks, and its fortresses and bastions.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void netherHasCavernsAndFortresses(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.NETHER);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER));
        DimensionType nether = registries.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.NETHER);
        ColumnBuilder builder = new ColumnBuilder(new NoiseBasedChunkGenerator(biomes, settings), registries, nether, SEED,
                UnaryOperator.identity(), helper.getLevel().getStructureManager());
        Set<Block> blocks = new HashSet<>();
        int[] counts = new int[4];
        long start = System.nanoTime();
        for (int spacing : new int[]{1, 4, 16}) {
            builder.build(spacing * 64, -spacing * 128, spacing, 64, (i, j, biome, layers) -> {
                counts[0]++;
                boolean lava = false;
                boolean cavern = false;
                for (ColumnBuilder.Layer layer : layers) {
                    blocks.add(layer.state().getBlock());
                    lava |= layer.state().is(Blocks.LAVA) && layer.top() == 32;
                    cavern |= layer.state().isAir() && layer.bottom() > 0 && layer.top() < 127;
                }
                counts[1] += layers.getFirst().state().is(Blocks.BEDROCK) ? 1 : 0;
                counts[2] += lava ? 1 : 0;
                counts[3] += cavern ? 1 : 0;
            });
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        RealStructures structures = builder.realStructures();
        Set<String> kinds = new HashSet<>();
        if (structures != null) {
            for (RealStructures.Built built : structures.around(-1500, -1500, 1500, 1500)) {
                kinds.add(built.name());
            }
        }
        long failures = structures != null ? structures.takeFailures() : 0;
        DhTurbo.LOGGER.info("Nether: {} columns ({} ms), bedrock floor {}, lava sea {}, caverns {}, blocks {}, structures {}, {} failed",
                counts[0], millis, counts[1], counts[2], counts[3], blocks.size(), kinds, failures);
        if (counts[1] < counts[0] || counts[2] < counts[0] / 10 || counts[3] < counts[0] / 4) {
            helper.fail("Nether columns lack floor, lava or caverns: " + java.util.Arrays.toString(counts));
        } else if (!blocks.contains(Blocks.NETHERRACK) || blocks.size() < 6) {
            helper.fail("Nether surface rules missing: " + blocks);
        } else if (!kinds.contains("minecraft:fortress") || !kinds.contains("minecraft:bastion_remnant") || failures > 0) {
            helper.fail("Nether structures missing or failing: " + kinds + ", " + failures + " failed");
        }
        helper.succeed();
    }

    /** The features of worlds without one surface run on the virtual level: chorus in the End, fungi in the Nether. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void profileWorldsGrowTheirPlants(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        ColumnBuilder end = new ColumnBuilder(new NoiseBasedChunkGenerator(TheEndBiomeSource.create(registries.lookupOrThrow(Registries.BIOME)),
                registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.END)), registries,
                registries.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.END), SEED, UnaryOperator.identity(), null);
        ColumnBuilder nether = new ColumnBuilder(new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER)),
                registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.NETHER)), registries,
                registries.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.NETHER), SEED, UnaryOperator.identity(), null);
        Set<Block> grown = new HashSet<>();
        long failures = 0;
        long endNanos = 0;
        long netherNanos = 0;
        for (int tile = 0; tile < 16; tile++) {
            int x = 1024 + tile % 4 * 256;
            int z = 1024 + tile / 4 * 256;
            long start = System.nanoTime();
            failures += end.build(x, z, 4, 64, (i, j, biome, layers) -> layers.forEach(layer -> grown.add(layer.state().getBlock())));
            long middle = System.nanoTime();
            failures += nether.build(x, z, 2, 64, (i, j, biome, layers) -> layers.forEach(layer -> grown.add(layer.state().getBlock())));
            endNanos += middle - start;
            netherNanos += System.nanoTime() - middle;
        }
        DhTurbo.LOGGER.info("Features in the End and the Nether: {} kinds of block, {} failed, {} ms per End tile, {} ms per Nether tile",
                grown.size(), failures, endNanos / 16_000_000, netherNanos / 16_000_000);
        if (failures > 0) {
            helper.fail(failures + " features failed");
        } else if (!grown.contains(Blocks.CHORUS_PLANT)) {
            helper.fail("No chorus on distant End islands");
        } else if (!grown.contains(Blocks.CRIMSON_STEM) && !grown.contains(Blocks.WARPED_STEM) && !grown.contains(Blocks.BASALT)) {
            helper.fail("No fungi or basalt in the distant Nether: " + grown);
        }
        helper.succeed();
    }

    /** End islands float: end stone with open space under it, not pillars down to the bottom of the world. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void endIslandsFloat(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.END);
        TheEndBiomeSource biomes = TheEndBiomeSource.create(registries.lookupOrThrow(Registries.BIOME));
        DimensionType end = registries.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.END);
        ColumnBuilder builder = new ColumnBuilder(new NoiseBasedChunkGenerator(biomes, settings), registries, end, SEED,
                UnaryOperator.identity(), helper.getLevel().getStructureManager());
        int[] counts = new int[2];
        builder.build(-32, -32, 1, 64, (i, j, biome, layers) -> {
            boolean stone = false;
            for (ColumnBuilder.Layer layer : layers) {
                stone |= layer.state().is(Blocks.END_STONE);
            }
            if (stone) {
                counts[0]++;
                counts[1] += layers.getFirst().state().isAir() ? 1 : 0;
            }
        });
        Set<String> kinds = new HashSet<>();
        RealStructures structures = builder.realStructures();
        if (structures != null) {
            for (RealStructures.Built built : structures.around(1000, 1000, 3000, 3000)) {
                kinds.add(built.name());
            }
        }
        DhTurbo.LOGGER.info("End: {} island columns at the centre, {} with open space under them, structures {}",
                counts[0], counts[1], kinds);
        if (counts[0] < 1000 || counts[1] < counts[0]) {
            helper.fail("End islands do not float: " + counts[1] + " of " + counts[0] + " columns open below");
        } else if (!kinds.contains("minecraft:end_city")) {
            helper.fail("No end city found: " + kinds);
        }
        helper.succeed();
    }

    /** Vanilla keeps grass on steep slopes outside snowy mountains; the walls show the layers under it. */
    @GameTest(template = "empty")
    public static void steepSlopesKeepTheirTop(GameTestHelper helper) {
        var biomes = helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        Holder<Biome> slopes = biomes.getHolderOrThrow(Biomes.SNOWY_SLOPES);
        BlockState plainsTop = SurfaceDetail.top(plains, BiomeLook.of(plains), SEED, 0, 90, 0, true);
        BlockState slopesTop = SurfaceDetail.top(slopes, BiomeLook.of(slopes), SEED, 0, 150, 0, true);
        BlockState under = SurfaceDetail.subsurface(plainsTop, BiomeLook.of(plains), Blocks.STONE.defaultBlockState());
        if (!plainsTop.is(Blocks.GRASS_BLOCK) || !under.is(Blocks.DIRT)) {
            helper.fail("Steep plains should be grass over dirt: " + plainsTop + " over " + under);
        } else if (!slopesTop.is(Blocks.STONE)) {
            helper.fail("Steep snowy slopes should be stone: " + slopesTop);
        }
        helper.succeed();
    }

    /** Distant ground gets grass and the biome's own flowers, in plausible amounts. */
    @GameTest(template = "empty")
    public static void groundCoverFollowsBiomes(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        var biomes = registries.registryOrThrow(Registries.BIOME);
        Cover flowerForest = cover(biomes.getHolderOrThrow(Biomes.FLOWER_FOREST), Blocks.GRASS_BLOCK);
        Cover plains = cover(biomes.getHolderOrThrow(Biomes.PLAINS), Blocks.GRASS_BLOCK);
        Cover desert = cover(biomes.getHolderOrThrow(Biomes.DESERT), Blocks.SAND);
        DhTurbo.LOGGER.info("Ground cover: flower forest {}, plains {}, desert {}", flowerForest, plains, desert);
        if (flowerForest.flowers() < 0.2 || flowerForest.species() < 4) {
            helper.fail("Flower forest has too few flowers: " + flowerForest);
        } else if (plains.grass() < 0.35 || plains.flowers() > 0.06) {
            helper.fail("Plains cover is off: " + plains);
        } else if (desert.grass() > 0 || desert.flowers() > 0 || desert.other() > 0.05) {
            helper.fail("Desert cover is off: " + desert);
        }
        helper.succeed();
    }

    private record Cover(double flowers, double grass, double other, int species) {
    }

    private static Cover cover(Holder<Biome> biome, Block ground) {
        int samples = 4000;
        int flowers = 0;
        int grass = 0;
        int other = 0;
        Set<Block> species = new HashSet<>();
        Random random = new Random(5);
        for (int i = 0; i < samples; i++) {
            int x = random.nextInt(20_000) - 10_000;
            int z = random.nextInt(20_000) - 10_000;
            BlockState plant = GroundCover.at(SEED, x, 70, z, biome, biome, ground.defaultBlockState());
            if (plant == null) {
                continue;
            }
            if (plant.is(BlockTags.FLOWERS)) {
                flowers++;
                species.add(plant.getBlock());
            } else if (plant.is(Blocks.SHORT_GRASS) || plant.is(Blocks.FERN)) {
                grass++;
            } else {
                other++;
            }
        }
        return new Cover(flowers / (double) samples, grass / (double) samples, other / (double) samples, species.size());
    }

    /**
     * A client rebuilds the server's generator from its own data packs: the description must resolve and the rebuilt
     * generator must produce exactly the server's terrain.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void worldgenRebuiltFromOwnDataPacks(GameTestHelper helper) {
        RegistryAccess server = helper.getLevel().registryAccess();
        Holder<NoiseGeneratorSettings> settings = server.registryOrThrow(Registries.NOISE_SETTINGS)
                .getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(server
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        LevelGenInfo info = LevelGenInfo.describe(Level.OVERWORLD, settings, biomes, server).orElseThrow();
        RegistryAccess loaded = WorldgenLoader.get();
        LevelGenInfo.Resolved resolved = info.resolve(loaded);
        if (resolved == null || !resolved.same()) {
            helper.fail("The worldgen loaded from data packs does not match the server's: " + info);
            return;
        }
        SurfaceSampler original = new SurfaceSampler(server, settings.value(), biomes, SEED);
        SurfaceSampler rebuilt = new SurfaceSampler(loaded, resolved.settings().value(), resolved.biomeSource(), SEED);
        Random random = new Random(3);
        for (int i = 0; i < 200; i++) {
            int x = random.nextInt(200_000) - 100_000;
            int z = random.nextInt(200_000) - 100_000;
            int expected = original.surfaceHeight(x, z, 64);
            int actual = rebuilt.surfaceHeight(x, z, 64);
            if (expected != actual || !original.biome(x, expected, z).is(rebuilt.biome(x, actual, z).unwrapKey().orElseThrow())) {
                helper.fail("Rebuilt generator differs at " + x + " " + z + ": " + expected + " vs " + actual);
                return;
            }
        }
        // Structures from the client's own templates land where the server's do.
        if (WorldgenLoader.templates() == null) {
            helper.fail("Structure templates cannot be read from the data packs");
            return;
        }
        RealStructures serverStructures = new RealStructures(new NoiseBasedChunkGenerator(biomes, settings), original,
                helper.getLevel().getStructureManager(), SEED, server, helper.getLevel().dimensionType());
        RealStructures clientStructures = new RealStructures(resolved.generator(), rebuilt, WorldgenLoader.templates(), SEED,
                loaded, helper.getLevel().dimensionType());
        Set<String> expected = new HashSet<>();
        for (RealStructures.Built built : serverStructures.around(-800, -800, 800, 800)) {
            expected.add(built.name() + " " + built.box());
        }
        Set<String> actual = new HashSet<>();
        for (RealStructures.Built built : clientStructures.around(-800, -800, 800, 800)) {
            actual.add(built.name() + " " + built.box());
        }
        if (expected.isEmpty() || !expected.equals(actual)) {
            helper.fail("Structures built from the client's data differ: " + expected + " vs " + actual);
            return;
        }
        helper.succeed();
    }

    /** Terrain and biomes share column caches: not a single biome may come out different from the game's sampler. */
    /** A mod on the server changed the surface rules: other settings, same land. Clients decide by the land. */
    @GameTest(template = "empty")
    public static void clientsJudgeTheTerrainNotItsSettings(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        Registry<NoiseGeneratorSettings> all = registries.registryOrThrow(Registries.NOISE_SETTINGS);
        NoiseGeneratorSettings overworld = all.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        NoiseBasedChunkGenerator real = new NoiseBasedChunkGenerator(biomes, all.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD));
        TerrainCheck.Reference sampled = TerrainCheck.reference(-64, 320, false, real,
                RandomState.create(overworld, registries.lookupOrThrow(Registries.NOISE), SEED), LevelHeightAccessor.create(-64, 384), SEED);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        TerrainCheck.Reference.STREAM_CODEC.encode(buffer, sampled);
        TerrainCheck.Reference received = TerrainCheck.Reference.STREAM_CODEC.decode(buffer);
        helper.assertTrue(received.equals(sampled) && !buffer.isReadable(), "samples survive the network");

        LevelGenInfo info = LevelGenInfo.describe(Level.OVERWORLD, all.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD), biomes,
                registries).orElseThrow();
        LevelGenInfo.Resolved resolved = new LevelGenInfo(info.dimension(), info.settings(), info.biomeSource(),
                info.fingerprint() + 1).resolve(WorldgenLoader.get());
        helper.assertTrue(resolved != null && !resolved.same(), "other settings are noticed");
        SurfaceSampler ours = new SurfaceSampler(WorldgenLoader.get(), resolved.settings().value(), resolved.biomeSource(), SEED);
        TerrainCheck.Result same = TerrainCheck.compare(ours, null, received, SEED);
        helper.assertTrue(same.passed(), "the same land is accepted: " + same);
        SurfaceSampler amplified = new SurfaceSampler(registries, all.getOrThrow(NoiseGeneratorSettings.AMPLIFIED), biomes, SEED);
        helper.assertFalse(TerrainCheck.compare(amplified, null, received, SEED).passed(), "other land is refused");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void sharedColumnCachesKeepTheBiomes(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        NoiseGeneratorSettings settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        SurfaceSampler sampler = new SurfaceSampler(registries, settings, biomes, SEED);
        Random random = new Random(7);
        for (int i = 0; i < 4000; i++) {
            int x = random.nextInt(200_000) - 100_000;
            int z = random.nextInt(200_000) - 100_000;
            // Probing the terrain first fills the caches the biome then reads.
            int height = sampler.surfaceHeight(x & ~3, z & ~3, 64);
            int quartX = x >> 2;
            int quartY = height >> 2;
            int quartZ = z >> 2;
            Holder<Biome> expected = biomes.getNoiseBiome(quartX, quartY, quartZ, sampler.randomState().sampler());
            if (sampler.noiseBiome(quartX, quartY, quartZ) != expected) {
                helper.fail("Biome differs from the game's sampler at quart " + quartX + " " + quartY + " " + quartZ);
                return;
            }
        }
        helper.succeed();
    }

    /** A noise compiler this mod does not know by name is told by its router refusing to be rewritten. */
    @GameTest(template = "empty")
    public static void compiledRoutersAreRecognised(GameTestHelper helper) {
        NoiseRouter plain = helper.getLevel().registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD).noiseRouter();
        NoiseRouter compiled = new NoiseRouter(plain.barrierNoise(), plain.fluidLevelFloodednessNoise(), plain.fluidLevelSpreadNoise(),
                plain.lavaNoise(), plain.temperature(), plain.vegetation(), plain.continents(), plain.erosion(), plain.depth(),
                plain.ridges(), plain.initialDensityWithoutJaggedness(), new Compiled(), plain.veinToggle(), plain.veinRidged(),
                plain.veinGap());
        helper.assertTrue(NoiseWiring.rewritable(plain), "the game's own router is rewritten");
        helper.assertFalse(NoiseWiring.rewritable(compiled), "a compiled one is not");
        helper.succeed();
    }

    private static final class Compiled implements DensityFunction.SimpleFunction {
        @Override
        public double compute(FunctionContext context) {
            return 0;
        }

        @Override
        public DensityFunction mapAll(Visitor visitor) {
            throw new UnsupportedOperationException("Unsupported transformation");
        }

        @Override
        public double minValue() {
            return 0;
        }

        @Override
        public double maxValue() {
            return 0;
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException();
        }
    }

    /** Columns a cell or more apart stand on cell corners: each must have its own search's height, not a lerp. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void wideColumnsKeepTheirOwnHeight(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        NoiseGeneratorSettings settings = registries.registryOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(registries
                .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        SurfaceSampler sampler = new SurfaceSampler(registries, settings, biomes, SEED);
        SurfaceTile tile = SurfaceTile.generate(sampler, 4096, -8192, 8, 32, 1, false);
        for (int j = 0; j < tile.width; j++) {
            for (int i = 0; i < tile.width; i++) {
                int height = tile.height(i, j);
                if (sampler.surfaceHeight(tile.minX + i * 8, tile.minZ + j * 8, height) != height) {
                    helper.fail("Column " + i + " " + j + " is not its own search's height");
                    return;
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void benchmark(GameTestHelper helper) {
        if (System.getenv("DHTURBO_BENCH") != null) {
            int threads = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
            for (String line : overworldBenchmark(helper.getLevel().registryAccess()).run(6, threads)) {
                DhTurbo.LOGGER.info("[bench] {}", line);
            }
        }
        helper.succeed();
    }

    private static SurfaceBenchmark overworldBenchmark(RegistryAccess registries) {
        return new SurfaceBenchmark(registries,
                registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD),
                MultiNoiseBiomeSource.createFromPreset(registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                        .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)),
                SEED);
    }

    /**
     * Villages, outposts, bastions and every other jigsaw structure get the same pieces from our assembler as from the
     * game's own code: the saved form (elements, boxes, rotations, junctions, in order) is compared.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void jigsawsLaidOutLikeVanilla(GameTestHelper helper) throws Exception {
        RealStructures structures = overworldStructures(helper);
        StructurePieceSerializationContext context = StructurePieceSerializationContext.fromLevel(helper.getLevel());
        // DHTURBO_JIGSAWS=<starts of each structure> for a thorough check.
        int tries = Integer.parseInt(System.getenv().getOrDefault("DHTURBO_JIGSAWS", "4"));
        for (Holder<Structure> structure : helper.getLevel().registryAccess().lookupOrThrow(Registries.STRUCTURE).listElements()
                .filter(entry -> entry.value() instanceof JigsawStructure).toList()) {
            long[] nanos = new long[2];
            int pieces = 0;
            for (int i = 0; i < tries; i++) {
                ChunkPos chunk = new ChunkPos(37 * i - 700, 911 - 53 * i);
                long begin = System.nanoTime();
                StructureStart vanilla = structures.startAnywhere(structure, chunk, false);
                long middle = System.nanoTime();
                StructureStart ours = structures.startAnywhere(structure, chunk, true);
                nanos[0] += middle - begin;
                nanos[1] += System.nanoTime() - middle;
                pieces += vanilla.getPieces().size();
                if (!vanilla.createTag(context, chunk).equals(ours.createTag(context, chunk))) {
                    helper.fail(structure.getRegisteredName() + " at " + chunk + " is laid out differently: "
                            + ours.getPieces().size() + " pieces, vanilla " + vanilla.getPieces().size());
                    return;
                }
            }
            DhTurbo.LOGGER.info("{}: {} starts, {} pieces, vanilla {} ms, ours {} ms", structure.getRegisteredName(), tries,
                    pieces, nanos[0] / 1_000_000, nanos[1] / 1_000_000);
        }
        helper.succeed();
    }

    /**
     * A structure looks the same whatever was built before it: pieces that settle on the ground when first placed
     * (shipwrecks, ruins, igloos) once kept the exact build's height in the coarse one.
     */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void structuresDoNotDependOnEarlierBuilds(GameTestHelper helper) {
        List<RealStructures.Built> alone = overworldStructures(helper).around(-1500, -1500, 1500, 1500, false);
        RealStructures structures = overworldStructures(helper);
        structures.around(-1500, -1500, 1500, 1500, true);
        List<RealStructures.Built> after = structures.around(-1500, -1500, 1500, 1500, false);
        for (RealStructures.Built built : alone) {
            RealStructures.Built second = same(after, built);
            for (int x = built.minX(); second != null && x < built.minX() + built.sizeX(); x++) {
                for (int z = built.minZ(); z < built.minZ() + built.sizeZ(); z++) {
                    RealStructures.Column expected = built.columnAt(x, z);
                    RealStructures.Column column = second.columnAt(x, z);
                    if (expected == null ? column != null : column == null || expected.top() != column.top()
                            || !Arrays.equals(expected.states(), column.states())) {
                        helper.fail(built.name() + " at " + x + " " + z + " depends on an earlier build");
                        return;
                    }
                }
            }
            if (second == null) {
                helper.fail(built.name() + " is missing after an earlier build");
                return;
            }
        }
        helper.succeed();
    }

    /**
     * Features on the virtual level run without vanilla's streams of positions. Each feature of the game must put the same
     * blocks there and leave the random where vanilla's own streams leave it, or every later tree of a chunk moves.
     */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void placementsFollowVanilla(GameTestHelper helper) {
        ServerLevel server = helper.getLevel();
        RegistryAccess registries = server.registryAccess();
        ChunkGenerator generator = new NoiseBasedChunkGenerator(
                MultiNoiseBiomeSource.createFromPreset(registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                        .getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD)),
                registries.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD));
        List<Holder.Reference<Biome>> biomes = registries.registryOrThrow(Registries.BIOME).holders().toList();
        int placedSomething = 0;
        for (Holder.Reference<PlacedFeature> holder : registries.registryOrThrow(Registries.PLACED_FEATURE).holders().toList()) {
            PlacedFeature feature = holder.value();
            Holder<Biome> biome = biomes.stream()
                    .filter(each -> generator.getBiomeGenerationSettings(each).hasFeature(feature)).findFirst().orElse(biomes.getFirst());
            for (int seed = 0; seed < 4; seed++) {
                BlockPos origin = new BlockPos(0, server.getMinBuildHeight(), 0);
                WorldGenLevel ours = flatLevel(server, biome);
                RandomSource ourRandom = RandomSource.create(seed);
                feature.placeWithBiomeCheck(ours, generator, ourRandom, origin);
                if (VirtualLevels.failures(ours) > 0) {
                    break;
                }
                WorldGenLevel vanilla = flatLevel(server, biome);
                RandomSource vanillaRandom = RandomSource.create(seed);
                placeWithStreams(feature, new PlacementContext(vanilla, generator, Optional.of(feature)), vanillaRandom, origin);
                boolean placed = false;
                for (BlockPos pos : BlockPos.betweenClosed(-24, 40, -24, 40, 110, 40)) {
                    BlockState state = ours.getBlockState(pos);
                    placed |= pos.getY() >= 70 && !state.isAir();
                    // Vanilla shuffles the places for a bee nest without the seed: no two runs agree on them.
                    if (state != vanilla.getBlockState(pos) && !state.is(Blocks.BEE_NEST)
                            && !vanilla.getBlockState(pos).is(Blocks.BEE_NEST)) {
                        helper.fail(holder.key().location() + " puts " + state + " at " + pos + ", vanilla " + vanilla.getBlockState(pos));
                        return;
                    }
                }
                if (ourRandom.nextLong() != vanillaRandom.nextLong()) {
                    helper.fail(holder.key().location() + " uses the random differently than vanilla");
                    return;
                }
                placedSomething += placed ? 1 : 0;
            }
        }
        helper.assertTrue(placedSomething > 100, "Only " + placedSomething + " placements put something on the ground");
        helper.succeed();
    }

    private static WorldGenLevel flatLevel(ServerLevel server, Holder<Biome> biome) {
        return VirtualLevels.flat(70, biome, SEED, server.getMinBuildHeight(), server.getHeight(), server.registryAccess(),
                server.dimensionType());
    }

    /** {@code PlacedFeature.placeWithContext} as vanilla writes it. */
    private static void placeWithStreams(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos origin) {
        Stream<BlockPos> positions = Stream.of(origin);
        for (PlacementModifier modifier : feature.placement()) {
            positions = positions.flatMap(pos -> modifier.getPositions(context, random, pos));
        }
        positions.forEach(pos -> feature.feature().value().place(context.getLevel(), context.generator(), random, pos));
    }

    // --- The generator's share of the PC ---

    /** Runs a governor on a PC whose frames take this long with so many workers; returns the average limit of the end. */
    private static double governed(LoadGovernor governor, IntToDoubleFunction frameMillis, int periods) {
        LoadGovernor.Signal frame = governor.signal(22);
        double sum = 0;
        for (int i = 0; i < periods; i++) {
            frame.measured(frameMillis.applyAsDouble(governor.limit()));
            governor.update();
            sum += i >= periods / 2 ? governor.limit() : 0;
        }
        return sum / (periods - periods / 2);
    }

    @GameTest(template = "empty")
    public static void generatorSharesThePc(GameTestHelper helper) {
        double fast = governed(new LoadGovernor(8), workers -> 7 + workers, 200);
        helper.assertTrue(fast == 8, "Good frames, but only " + fast + " of 8 workers");
        // 20 ms alone, 60 ms with all workers: a quarter more than alone is what the generator may cost.
        double weak = governed(new LoadGovernor(8), workers -> 20 + 5 * workers, 200);
        helper.assertTrue(weak < 4.5, "Frames suffer from the workers, but " + weak + " of 8 run");
        double small = governed(new LoadGovernor(2), workers -> workers == 1 ? 25 : 50, 200);
        helper.assertTrue(small >= 1 && small < 1.3, "Of 2 workers the second doubles the frame time, but " + small + " run");
        double slowCard = governed(new LoadGovernor(8), workers -> 50, 200);
        helper.assertTrue(slowCard > 6.5, "Frames are slow without the workers too, but only " + slowCard + " of 8 run");
        double hitches = governed(new LoadGovernor(8), new IntToDoubleFunction() {
            private int period;

            @Override
            public double applyAsDouble(int workers) {
                return ++period % 5 == 0 ? 120 : 10;
            }
        }, 200);
        helper.assertTrue(hitches == 8, "Single hitches held the workers back to " + hitches);
        LoadGovernor governor = new LoadGovernor(8);
        governed(governor, workers -> 20 + 10 * workers, 20);
        governor.release();
        helper.assertTrue(governor.limit() == 8, "Nobody is watching, but " + governor.limit() + " of 8 run");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void shortMemoryIsNoticed(GameTestHelper helper) {
        HeapPressure heap = new HeapPressure();
        long second = 1_000_000_000L;
        helper.assertTrue(heap.update(0.5, 0.02, second) == HeapPressure.Level.NONE, "Half a heap is plenty");
        helper.assertTrue(heap.update(0.95, 0.02, 2 * second) == HeapPressure.Level.CRITICAL, "The heap is full");
        helper.assertTrue(heap.update(0.7, 0, 3 * second) == HeapPressure.Level.CRITICAL, "One good collection ended it");
        helper.assertTrue(heap.update(0.7, 0, 9 * second) == HeapPressure.Level.NONE, "It never ended");
        helper.assertTrue(heap.update(0.5, 0.2, 10 * second) == HeapPressure.Level.TIGHT, "Collecting takes long");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void tileGateRunsEverything(GameTestHelper helper) {
        ForkJoinPool pool = new ForkJoinPool(4);
        AtomicInteger limit = new AtomicInteger(4);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger over = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(300);
        TileGate gate = new TileGate(pool, limit::get);
        for (int i = 0; i < 300; i++) {
            int tile = i;
            gate.execute(() -> {
                if (tile == 50) {
                    limit.set(1);
                } else if (tile == 200) {
                    limit.set(3);
                }
                over.accumulateAndGet(running.incrementAndGet(), Math::max);
                LockSupport.parkNanos(200_000);
                running.decrementAndGet();
                done.countDown();
                if (tile % 40 == 0) {
                    throw new IllegalStateException("a broken tile");
                }
            });
        }
        try {
            helper.assertTrue(done.await(10, TimeUnit.SECONDS), done.getCount() + " tiles never ran");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdown();
        }
        helper.assertTrue(over.get() <= 4, over.get() + " tiles at once");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void oldSwitchKeepsItsMeaning(GameTestHelper helper) {
        helper.assertTrue(OldConfig.generator(List.of("#Generate distant terrain", "enabled = false", "threads = 0"))
                == Config.Generator.DISTANT_HORIZONS, "Switched off before, on after the update");
        helper.assertTrue(OldConfig.generator(List.of("enabled = true")) == Config.Generator.TURBO, "Switched on before");
        helper.assertTrue(OldConfig.generator(List.of("generator = \"NONE\"")) == Config.Generator.TURBO, "No old switch");
        helper.succeed();
    }

    /** The compiled terrain noise must be vanilla's bit for bit, its bounds must hold, in every kind of world. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void compiledNoiseMatchesVanilla(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        for (ResourceKey<NoiseGeneratorSettings> key : List.of(NoiseGeneratorSettings.OVERWORLD,
                NoiseGeneratorSettings.AMPLIFIED, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.NETHER,
                NoiseGeneratorSettings.END, NoiseGeneratorSettings.CAVES, NoiseGeneratorSettings.FLOATING_ISLANDS)) {
            NoiseGeneratorSettings settings = registries.registryOrThrow(Registries.NOISE_SETTINGS).getOrThrow(key);
            NoiseRouter router = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), SEED).router();
            DensityCompiler.Session session = new DensityCompiler().session();
            RandomSource random = RandomSource.create(5);
            for (DensityFunction function : List.of(router.finalDensity(), router.initialDensityWithoutJaggedness(),
                    router.temperature(), router.vegetation(), router.continents(), router.erosion(), router.depth(),
                    router.ridges())) {
                Node vanilla = session.uncompiled(SurfaceSampler.columnCached(function));
                Node compiled = session.compile(function);
                for (int column = 0; column < 400; column++) {
                    int reach = column % 4 == 0 ? 29_000_000 : 20_000;
                    int x = random.nextInt(2 * reach) - reach;
                    int z = random.nextInt(2 * reach) - reach;
                    for (int level = 0; level < 8; level++) {
                        int y = settings.noiseSettings().minY() + random.nextInt(settings.noiseSettings().height());
                        if (!compiled.agrees(vanilla, x, y, z)
                                || compiled.positive(x, y + 8, z) != vanilla.at(x, y + 8, z) > 0) {
                            helper.fail(key.location() + ": a compiled density differs at " + x + " " + y + " " + z);
                            return;
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    /** The flat biome index must answer like vanilla's search, also exactly between biomes, where the last answer decides. */
    @GameTest(template = "empty", timeoutTicks = 2400)
    public static void biomeIndexMatchesVanilla(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        for (ResourceKey<MultiNoiseBiomeSourceParameterList> key : List.of(MultiNoiseBiomeSourceParameterLists.OVERWORLD,
                MultiNoiseBiomeSourceParameterLists.NETHER)) {
            Climate.ParameterList<Holder<Biome>> list = new Climate.ParameterList<>(registries
                    .registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(key).parameters().values());
            BiomeIndex.Search<Holder<Biome>> search = BiomeIndex.of(list).search();
            RandomSource random = RandomSource.create(6);
            long[] point = new long[6];
            for (int i = 0; i < 100_000; i++) {
                Climate.ParameterPoint corner = list.values().get(random.nextInt(list.values().size())).getFirst();
                List<Climate.Parameter> edges = List.of(corner.temperature(), corner.humidity(), corner.continentalness(),
                        corner.erosion(), corner.depth(), corner.weirdness());
                for (int d = 0; d < point.length; d++) {
                    // Steps along one axis like a walk through the world, every fourth value on the edge of a biome.
                    if (random.nextInt(4) == 0) {
                        point[d] = random.nextInt(4) == 0 ? random.nextInt(30_000) - 15_000
                                : random.nextBoolean() ? edges.get(d).min() : edges.get(d).max();
                    }
                }
                Holder<Biome> expected = list.findValue(new Climate.TargetPoint(point[0], point[1], point[2], point[3],
                        point[4], point[5]));
                if (search.find(point[0], point[1], point[2], point[3], point[4], point[5]) != expected) {
                    helper.fail(key.location() + ": another biome at " + Arrays.toString(point));
                    return;
                }
            }
        }
        helper.succeed();
    }

    /**
     * Vanilla's surface rules must run as our own program (its constructor compares it with the game's rules on samples
     * of every biome and falls back to them, which nobody would notice but by the speed), and the biome of a block must
     * be the one the level's own fuzzy zoom gives.
     */
    @GameTest(template = "empty")
    public static void surfaceRulesAreTranslated(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().registryAccess();
        var presets = registries.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
        var settings = registries.registryOrThrow(Registries.NOISE_SETTINGS);
        List<NoiseBasedChunkGenerator> generators = List.of(overworldGenerator(registries),
                new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(
                        presets.getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER)),
                        settings.getHolderOrThrow(NoiseGeneratorSettings.NETHER)),
                new NoiseBasedChunkGenerator(TheEndBiomeSource.create(registries.lookupOrThrow(Registries.BIOME)),
                        settings.getHolderOrThrow(NoiseGeneratorSettings.END)));
        Random random = new Random(5);
        for (NoiseBasedChunkGenerator generator : generators) {
            NoiseGeneratorSettings noise = generator.generatorSettings().value();
            SurfaceSampler sampler = new SurfaceSampler(registries, noise, generator.getBiomeSource(), SEED);
            VanillaSurface surface = new VanillaSurface(generator, sampler, registries, SEED);
            helper.assertTrue(surface.translated(), "the surface rules fell back to the game's objects");
            BiomeManager level = new BiomeManager(sampler::noiseBiome, BiomeManager.obfuscateSeed(SEED));
            for (int n = 0; n < 2000; n++) {
                BlockPos pos = new BlockPos(random.nextInt(8000) - 4000, random.nextInt(sampler.minY(), sampler.maxY()),
                        random.nextInt(8000) - 4000);
                VanillaSurface.Pass pass = surface.pass(pos.getX(), pos.getZ(), (x, z) -> 64, n % 2 == 0);
                Holder<Biome> biome = pass.biome(pos.getX(), pos.getY(), pos.getZ());
                helper.assertTrue(biome == level.getBiome(pos), "biome at " + pos + " is " + biome.getRegisteredName());
            }
        }
        helper.succeed();
    }
}
