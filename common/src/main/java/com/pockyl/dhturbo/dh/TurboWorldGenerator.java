package com.pockyl.dhturbo.dh;

import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiGeneratorPlan;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.generation.DhWorldGenerator;
import com.seibel.distanthorizons.core.level.AbstractDhServerLevel;
import com.seibel.distanthorizons.core.level.IDhLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.level.IDhServerLevel;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

import com.pockyl.dhturbo.surface.ExactChunks;
import com.pockyl.dhturbo.Config;
import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.platform.Platform;
import com.pockyl.dhturbo.surface.ColumnBuilder;
import com.pockyl.dhturbo.surface.NoiseBinder;
import com.pockyl.dhturbo.surface.SavedChunks;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Distant Horizons world generator that builds LODs straight from the terrain noise: surface, water, snow, ice and
 * fake trees, no chunks. Every detail level costs about the same, so the far horizon fills as fast as the near one.
 */
final class TurboWorldGenerator implements IDhApiWorldGenerator {
    /** Detail levels DH may ask for: 0 = one block per column, 12 = 4096 blocks per column. */
    private static final byte MAX_DETAIL = 12;
    private static final int MAX_LIGHT = 15;
    private final IDhApiLevelWrapper levelWrapper;
    private final ResourceKey<Level> dimension;
    private final LodTileWriter writer;
    /** Replaces tiles near the players with real generation while idle; unused on clients. */
    private final ExactRefiner refiner;
    /** Request statistics in the log, developer runs only. */
    private final GeneratorStats stats;
    private final AtomicInteger loggedErrors = new AtomicInteger();
    private final boolean dedicatedServer;
    /** DH's own generator, which takes over while DH Turbo is switched off. Created on first use. */
    private volatile IDhApiWorldGenerator dhGenerator;
    private volatile boolean dhGeneratorUnavailable;
    /**
     * Full-detail tiles this generator filled since the level loaded, for {@code real_chunks_nearby}: when DH asks for
     * one again, it wants real chunks. Tiles from earlier sessions are recognised by their generation step.
     */
    private final Set<Long> fastDetailTiles = ConcurrentHashMap.newKeySet();
    private static final int FAST_TILES_KEPT = 65_536;
    /** The generator of each dimension, until Distant Horizons closes it or the server stops. */
    private static final Map<ResourceKey<Level>, TurboWorldGenerator> GENERATORS = new ConcurrentHashMap<>();

    TurboWorldGenerator(IDhApiLevelWrapper levelWrapper, ServerLevel level, NoiseBasedChunkGenerator generator) {
        if (DhTurbo.DEBUG) {
            WorldLeak.loaded(level);
        }
        this.levelWrapper = levelWrapper;
        this.dimension = level.dimension();
        this.dedicatedServer = level.getServer().isDedicatedServer();
        this.stats = DhTurbo.DEBUG ? new GeneratorStats(level, levelWrapper.getDimensionName()) : null;
        // A world created without structures gets none in the distance either.
        boolean structures = level.getServer().getWorldData().worldGenOptions().generateStructures();
        this.writer = new LodTileWriter(levelWrapper, generator, level.registryAccess(), level.dimensionType(),
                level.getSeed(), UnaryOperator.identity(), structures ? level.getStructureManager() : null, stats,
                () -> Players.positions(level), NoiseBinder.of(level));
        this.refiner = new ExactRefiner(level, levelWrapper, new ExactChunks(level, generator), new SavedChunks(level),
                () -> Players.positions(level), this::realData);
        // Left over from the last world when Distant Horizons never closed that generator.
        TurboWorldGenerator previous = GENERATORS.put(dimension, this);
        if (previous != null) {
            previous.stop();
        }
    }

    /** Whether Distant Horizons holds data from a real chunk (or a refined one) for this chunk. */
    private boolean realData(int chunkX, int chunkZ) {
        try {
            long section = DhSectionPos.encode((byte) 6, chunkX >> 2, chunkZ >> 2);
            ByteArrayList steps = new ByteArrayList();
            dhServerLevel().getFullDataProvider().repo.getColumnGenerationStepForPos(section, steps);
            int index = FullDataSourceV2.relativePosToIndex((chunkX & 3) * 16, (chunkZ & 3) * 16);
            return index < steps.size() && steps.getByte(index) == EDhApiWorldGenerationStep.LIGHT.value;
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /**
     * The server stopped. Distant Horizons closes only generators it has used; the threads of the others would run on and
     * keep the whole world in memory.
     */
    static void serverStopped() {
        GENERATORS.values().forEach(TurboWorldGenerator::stop);
        GENERATORS.clear();
        WorkerPool.retire();
    }

    /** Distant Horizons lost its data: saved chunks and exact terrain are needed again. */
    static void forgetProgress() {
        GENERATORS.values().forEach(generator -> generator.refiner.forgetProgress());
    }

    /** The refiner of a dimension, for the measuring tools. */
    static ExactRefiner refiner(ResourceKey<Level> dimension) {
        TurboWorldGenerator generator = GENERATORS.get(dimension);
        return generator == null ? null : generator.refiner;
    }

    /** The column builder of this level's tiles. */
    ColumnBuilder builder() {
        return writer.builder();
    }

    /**
     * The generator answering requests right now: DH's own one while DH Turbo is switched off, this dimension is in
     * {@code excluded_dimensions} or the player asked for existing chunks only.
     */
    private IDhApiWorldGenerator delegate() {
        return drawsItself() ? null : dhGenerator();
    }

    /** Whether this generator draws its tiles itself right now, rather than handing them to DH's own generator. */
    boolean drawsItself() {
        return Config.generates(dimension) && !DhIntegration.existingChunksOnly();
    }

    /** DH's own generator, created on first use; null when it cannot be created. */
    private IDhApiWorldGenerator dhGenerator() {
        if (dhGeneratorUnavailable) {
            return null;
        }
        IDhApiWorldGenerator generator = dhGenerator;
        if (generator == null) {
            synchronized (this) {
                generator = dhGenerator;
                if (generator == null) {
                    try {
                        // DH internals: its generator needs the DH level, which exists once the level finished loading.
                        IDhLevel dhLevel = SharedApi.getAbstractDhWorld().getLevel((ILevelWrapper) levelWrapper);
                        generator = new DhWorldGenerator((IDhServerLevel) dhLevel);
                        dhGenerator = generator;
                    } catch (RuntimeException | LinkageError e) {
                        dhGeneratorUnavailable = true;
                        DhTurbo.LOGGER.error("Cannot hand generation back to Distant Horizons; DH Turbo keeps generating", e);
                        return null;
                    }
                }
            }
        }
        return generator;
    }

    @Override
    public byte getSmallestDataDetailLevel() {
        IDhApiWorldGenerator delegate = delegate();
        return delegate != null ? delegate.getSmallestDataDetailLevel() : 0;
    }

    @Override
    public byte getLargestDataDetailLevel() {
        IDhApiWorldGenerator delegate = delegate();
        return delegate != null ? delegate.getLargestDataDetailLevel() : MAX_DETAIL;
    }

    @Override
    public EDhApiWorldGeneratorReturnType getReturnType() {
        IDhApiWorldGenerator delegate = delegate();
        return delegate != null ? delegate.getReturnType() : EDhApiWorldGeneratorReturnType.API_DATA_SOURCES;
    }

    @Override
    public boolean runApiValidation() {
        IDhApiWorldGenerator delegate = delegate();
        return delegate != null ? delegate.runApiValidation() : Platform.INSTANCE.isDevelopment();
    }

    @Override
    public CompletableFuture<Void> generateLod(int chunkPosMinX, int chunkPosMinZ, int lodPosX, int lodPosZ,
                                              byte detailLevel, IDhApiFullDataSource dataSource,
                                              EDhApiDistantGeneratorMode generatorMode, ExecutorService dhThreadPool,
                                              Consumer<IDhApiFullDataSource> resultConsumer) {
        IDhApiWorldGenerator delegate = delegate();
        if (delegate == null && wantsRealChunks(lodPosX, lodPosZ, detailLevel)) {
            delegate = dhGenerator();
        }
        if (delegate != null) {
            return delegate.generateLod(chunkPosMinX, chunkPosMinZ, lodPosX, lodPosZ, detailLevel, dataSource,
                    generatorMode, dhThreadPool, resultConsumer);
        }
        boolean fullDetail = detailLevel == 0;
        long sectionPos = DhSectionPos.encode((byte) (detailLevel + 6), lodPosX, lodPosZ);
        int minX = chunkPosMinX * 16;
        int minZ = chunkPosMinZ * 16;
        int spacing = 1 << detailLevel;
        int halfWidth = dataSource.getWidthInDataColumns() * spacing / 2;
        if (stats != null) {
            stats.request(detailLevel, lodPosX, lodPosZ, minX + halfWidth, minZ + halfWidth);
        }
        boolean preview = HorizonFill.takePreview(sectionPos);
        return CompletableFuture.runAsync(() -> {
            long start = TurboActivity.started();
            try {
                writer.fill(minX, minZ, spacing, preview, dataSource);
            } catch (RuntimeException | Error e) {
                TurboActivity.failed();
                // DH swallows failed futures silently; without this a broken tile is just a hole in the horizon.
                if (stats != null) {
                    stats.error();
                }
                if (loggedErrors.incrementAndGet() <= 10) {
                    DhTurbo.LOGGER.error("Failed to generate LOD tile at block {} {}, detail {}", minX, minZ, detailLevel, e);
                }
                throw e;
            }
            TurboActivity.finished(start);
            preserveRealChildren(detailLevel, lodPosX, lodPosZ, dataSource);
            if (!dedicatedServer) {
                keepToItself(dataSource);
            }
            if (fullDetail && Config.REAL_CHUNKS_NEARBY.get()) {
                if (fastDetailTiles.size() > FAST_TILES_KEPT) {
                    fastDetailTiles.clear();
                }
                fastDetailTiles.add(sectionPos);
            }
            resultConsumer.accept(dataSource);
        }, WorkerPool.tiles());
    }

    /**
     * A tile is its section's whole data, so nothing is passed to other detail levels: DH would rewrite and rebuild up to
     * eight parents for each tile (which then have little or no data of their own) and fill every child with stretched
     * columns, level by level, far more work than the tile itself. A section DH later wants is simply generated. A
     * dedicated server keeps DH's way: its pregeneration only asks for full detail and relies on the parents being filled.
     */
    static void keepToItself(IDhApiFullDataSource dataSource) {
        if (dataSource instanceof FullDataSourceV2 tile) {
            tile.applyToParent = false;
            tile.applyToChildren = false;
        }
    }

    private void preserveRealChildren(byte detailLevel, int lodPosX, int lodPosZ, IDhApiFullDataSource dataSource) {
        if (detailLevel <= 0 || detailLevel > 4 || !(dataSource instanceof FullDataSourceV2 targetTile)) {
            return;
        }
        try {
            FullDataSourceProviderV2 provider = this.dhServerLevel().getFullDataProvider();
            int span = 1 << detailLevel;
            int baseX = lodPosX * span;
            int baseZ = lodPosZ * span;
            ByteArrayList steps = new ByteArrayList();
            for (int dz = 0; dz < span; dz++) {
                for (int dx = 0; dx < span; dx++) {
                    long childPos = DhSectionPos.encode((byte) 6, baseX + dx, baseZ + dz);
                    steps.clear();
                    provider.repo.getColumnGenerationStepForPos(childPos, steps);
                    if (!hasLightStep(steps)) {
                        continue;
                    }
                    try (FullDataSourceV2 childTile = provider.get(childPos)) {
                        if (childTile != null) {
                            targetTile.updateFromDataSource(childTile);
                        }
                    }
                }
            }
        } catch (LinkageError | RuntimeException ignored) {
        }
    }

    private static boolean hasLightStep(ByteArrayList steps) {
        byte light = EDhApiWorldGenerationStep.LIGHT.value;
        for (int i = 0; i < steps.size(); i++) {
            if (steps.getByte(i) == light) {
                return true;
            }
        }
        return false;
    }

    /**
     * With {@code real_chunks_nearby} and a DH plan that generates chunks: whether this request is the chunk pass. Under
     * {@code SURFACE_THEN_CHUNKS} DH asks again for full-detail tiles until they come from real chunks, so a tile this
     * generator already filled is handed to DH's generator; the first request still gets the fast tile. Under
     * {@code CHUNKS_ONLY} every request goes to DH.
     */
    private boolean wantsRealChunks(int lodPosX, int lodPosZ, byte detailLevel) {
        if (!Config.REAL_CHUNKS_NEARBY.get()) {
            return false;
        }
        EDhApiGeneratorPlan plan = plan();
        if (plan == null || !plan.chunkGenEnabled) {
            return false;
        }
        if (!plan.surfaceGenEnabled) {
            return true;
        }
        if (detailLevel != 0) {
            return false;
        }
        long sectionPos = DhSectionPos.encode((byte) 6, lodPosX, lodPosZ);
        if (fastDetailTiles.remove(sectionPos)) {
            return true;
        }
        try {
            // A fast tile from an earlier session: its columns carry our step, real chunks carry LIGHT.
            ByteArrayList steps = new ByteArrayList();
            dhServerLevel().getFullDataProvider().repo.getColumnGenerationStepForPos(sectionPos, steps);
            for (int i = 0; i < steps.size(); i++) {
                if (steps.getByte(i) == EDhApiWorldGenerationStep.FEATURES.value) {
                    return true;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // DH internals changed: keep generating fast.
        }
        return false;
    }

    private EDhApiGeneratorPlan plan() {
        try {
            return dhServerLevel().getFullDataProvider().getGeneratorPlan();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private AbstractDhServerLevel dhServerLevel() {
        return (AbstractDhServerLevel) SharedApi.getAbstractDhWorld().getLevel((ILevelWrapper) levelWrapper);
    }

    @Override
    public void preGeneratorTaskStart() {
        IDhApiWorldGenerator generator = dhGenerator;
        if (generator != null) {
            generator.preGeneratorTaskStart();
        }
    }

    /** Ends this generator's own threads. */
    private void stop() {
        refiner.close();
        writer.close();
    }

    @Override
    public void close() {
        stop();
        GENERATORS.remove(dimension, this);
        IDhApiWorldGenerator generator = dhGenerator;
        if (generator != null) {
            generator.close();
        }
    }
}
