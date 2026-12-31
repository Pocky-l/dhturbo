package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.ticks.TickPriority;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.platform.Platform;
import com.pockyl.dhturbo.world.version.WorldgenApi;

import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A pretend world for running vanilla features without chunks: reads come from the approximate terrain (ground,
 * top block, sea), writes are recorded. {@link WorldGenLevel} is a huge interface; {@link View} implements the
 * handful of methods features and placement modifiers use, default methods run as written on top of them, anything
 * else throws and the feature (or structure piece) is skipped there.
 * <p>
 * A plain class rather than a dynamic proxy: outside the development environment Fabric, and Forge on 1.20.1, run
 * Minecraft under other method names, which a proxy dispatching by name would not recognise.
 */
final class VirtualLevel {
    /** Approximate terrain the features are placed on. */
    interface Terrain {
        /** First non-solid Y of the column. */
        int ground(int x, int z);

        /** Block on top of the ground, before snow (vanilla adds snow after vegetation). */
        BlockState top(int x, int z);

        Holder<Biome> biome(int x, int y, int z);

        /**
         * For worlds without a single surface (the Nether, the End): whether the block is rock. Null for height-field
         * terrain, which is rock below {@link #ground} and open above.
         */
        default Boolean solid(int x, int y, int z) {
            return null;
        }

        /** The block at this place when the terrain knows it exactly, or null to go by {@link #solid}. */
        @Nullable
        default BlockState block(int x, int y, int z) {
            return null;
        }

        /**
         * Whether the block is certainly rock of some kind, for terrain that needs longer to say which: many features
         * only look for open space. False says nothing.
         */
        default boolean rockAt(int x, int y, int z) {
            return false;
        }

        /** Every block the terrain of a chunk is made of, by id, or null when there is no telling. */
        @Nullable
        default BitSet present(int chunkX, int chunkZ) {
            return null;
        }

        /** The world's rock and fluid, for {@link #solid} terrain. */
        default BlockState rock() {
            return Blocks.STONE.defaultBlockState();
        }

        default BlockState fluid() {
            return Blocks.WATER.defaultBlockState();
        }
    }

    private static final Map<String, Boolean> REPORTED = new ConcurrentHashMap<>();

    private final Terrain terrain;
    private final long seed;
    private final int minY;
    private final int height;
    private final int seaLevel;
    private final RegistryAccess registries;
    private final DimensionType dimensionType;
    /**
     * What was placed. Heightmaps include placed trees, like vanilla's, so a second tree drawn on an occupied spot lands
     * on the first one's crown and fails its survival check instead of growing inside its trunk (that left jungle trees
     * without logs and crashed vanilla's cocoa decorator).
     */
    private final PlacedBlocks placed;
    private final Placements placements = new Placements(this);
    private final TreeLeaves leaves = new TreeLeaves(this);
    /** Runs disks and veins here, for worlds whose data packs shape the ground with them; else null. */
    @Nullable
    private GroundFeatures groundFeatures;
    /** Blocks of the terrain and the placed ones, for {@link BlockNeeds}. */
    @Nullable
    private BitSet present;
    private final Long2ObjectMap<BitSet> placedBlocks = new Long2ObjectOpenHashMap<>();
    private BlockState lastPlaced;
    private long lastChunk;
    /**
     * Answers {@code getChunk}: structure pieces mark fences, stairs and walls there for post-processing. Its own
     * blocks are never read; one chunk serves every position. It must refuse its sections: ore features lock the
     * section of every chunk they touch, and locking this one's twice froze the thread for good.
     */
    private ProtoChunk chunk;
    /** Placed features that threw here (counted for the stats line). */
    private int failures;
    /**
     * What {@code getRandom} answers. The game's is random every time (a desert pyramid picks its floor with it); here a
     * tile built again has to come out the same.
     */
    private RandomSource random;
    /** The level features and structure pieces are placed on. */
    final WorldGenLevel view = new View();

    VirtualLevel(Terrain terrain, long seed, int minY, int height, int seaLevel, RegistryAccess registries,
                 DimensionType dimensionType) {
        this.terrain = terrain;
        this.seed = seed;
        this.minY = minY;
        this.height = height;
        this.seaLevel = seaLevel;
        this.registries = registries;
        this.dimensionType = dimensionType;
        this.placed = new PlacedBlocks(minY, height);
    }

    /** Seeds {@code getRandom} for what is built here, so that not every structure of a world picks the same. */
    void seedRandom(long salt) {
        random = RandomSource.create(seed ^ salt);
    }

    void useGroundFeatures(GroundFeatures features) {
        groundFeatures = features;
    }

    @Nullable
    GroundFeatures groundFeatures() {
        return groundFeatures;
    }

    /** From here on {@link #present} is about this chunk and the ones around it: no feature reaches further. */
    void presentAround(int chunkX, int chunkZ) {
        present = null;
        if (groundFeatures == null || terrain.present(chunkX, chunkZ) == null) {
            return;
        }
        present = new BitSet();
        for (int x = chunkX - 1; x <= chunkX + 1; x++) {
            for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                present.or(terrain.present(x, z));
                BitSet written = placedBlocks.get(ChunkPos.asLong(x, z));
                if (written != null) {
                    present.or(written);
                }
            }
        }
        lastPlaced = null;
    }

    /** Every block around the current chunk, placed ones included, by id; null when there is no telling. */
    @Nullable
    BitSet present() {
        return present;
    }

    int seaLevel() {
        return seaLevel;
    }

    /** First non-solid Y of the terrain's column. */
    int ground(int x, int z) {
        return terrain.ground(x, z);
    }

    Placements placements() {
        return placements;
    }

    /** The placed blocks. */
    PlacedBlocks placed() {
        return placed;
    }

    /** Placed features that failed here so far. */
    int failures() {
        return failures;
    }

    BlockState blockState(BlockPos pos) {
        return blockState(pos.getX(), pos.getY(), pos.getZ());
    }

    BlockState blockState(int x, int y, int z) {
        BlockState written = placed.get(x, y, z);
        if (written == null && groundFeatures != null) {
            written = groundFeatures.ground(x, y, z);
        }
        return written != null ? written : terrainState(x, y, z);
    }

    private BlockState terrainState(int x, int y, int z) {
        BlockState exact = terrain.block(x, y, z);
        if (exact != null) {
            return exact;
        }
        Boolean solid = terrain.solid(x, y, z);
        if (solid != null) {
            return solid ? terrain.rock() : y < seaLevel ? terrain.fluid() : Blocks.AIR.defaultBlockState();
        }
        int ground = terrain.ground(x, z);
        if (y < ground - 1) {
            return y < ground - 4 ? Blocks.STONE.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        }
        if (y == ground - 1) {
            return ground <= seaLevel ? Blocks.SAND.defaultBlockState() : terrain.top(x, z);
        }
        return y < seaLevel ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    private boolean isAir(int x, int y, int z) {
        BlockState written = placed.get(x, y, z);
        if (written == null && groundFeatures != null) {
            written = groundFeatures.ground(x, y, z);
        }
        return written != null ? written.isAir() : !terrain.rockAt(x, y, z) && terrainState(x, y, z).isAir();
    }

    /**
     * {@code CountOnEveryLayerPlacement.findOnGroundYPosition}: the first open block above the {@code layer}-th floor
     * from {@code top} down (bedrock is none), or {@code Integer.MAX_VALUE}.
     */
    int floor(int x, int top, int z, int layer) {
        int passed = 0;
        boolean openAbove = open(x, top, z);
        for (int y = top - 1; y >= minY; y--) {
            boolean open = open(x, y, z);
            if (!open && openAbove && !blockState(x, y, z).is(Blocks.BEDROCK) && passed++ == layer) {
                return y + 1;
            }
            openAbove = open;
        }
        return Integer.MAX_VALUE;
    }

    /** Air, water or lava. */
    private boolean open(int x, int y, int z) {
        BlockState state = placed.get(x, y, z);
        if (state == null) {
            if (terrain.rockAt(x, y, z)) {
                return false;
            }
            state = terrainState(x, y, z);
        }
        return state.isAir() || state.is(Blocks.WATER) || state.is(Blocks.LAVA);
    }

    int height(Heightmap.Types type, int x, int z) {
        int ground = terrain.ground(x, z);
        int natural = switch (type) {
            case OCEAN_FLOOR, OCEAN_FLOOR_WG -> ground;
            default -> Math.max(ground, seaLevel);
        };
        if (type == Heightmap.Types.OCEAN_FLOOR_WG || type == Heightmap.Types.WORLD_SURFACE_WG) {
            // World generation heightmaps keep the terrain: later placements do not update them (a shipwreck spanning
            // two chunks would otherwise sink in the first and float in the second).
            return natural;
        }
        return Math.max(natural, placed.top(x, z));
    }

    private void place(BlockPos pos, BlockState state) {
        place(pos.getX(), pos.getY(), pos.getZ(), state);
    }

    void place(int x, int y, int z, BlockState state) {
        placed.set(x, y, z, state);
        if (groundFeatures != null) {
            groundFeatures.placed(x, z);
            if (present != null) {
                long chunk = ChunkPos.asLong(x >> 4, z >> 4);
                if (state != lastPlaced || chunk != lastChunk) {
                    int id = BlockNeeds.id(state);
                    present.set(id);
                    placedBlocks.computeIfAbsent(chunk, key -> new BitSet()).set(id);
                    lastPlaced = state;
                    lastChunk = chunk;
                }
            }
        }
    }

    private void remove(BlockPos pos) {
        place(pos, Blocks.AIR.defaultBlockState());
    }

    /** Thrown when a feature or piece wants to spawn an entity; its blocks are placed by then. */
    static final class NoEntities extends UnsupportedOperationException {
        NoEntities() {
            super("Virtual level has no entities");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    private ProtoChunk chunk() {
        if (chunk == null) {
            chunk = WorldgenApi.standInChunk(LevelHeightAccessor.create(minY, height), registries, () -> unsupported("getSection"));
        }
        return chunk;
    }

    private static UnsupportedOperationException unsupported(String method) {
        if (REPORTED.putIfAbsent(method, Boolean.TRUE) == null) {
            DhTurbo.LOGGER.info("A feature called unsupported {} on the virtual level; it is skipped there", method);
        }
        return new UnsupportedOperationException("Virtual level does not support " + method);
    }

    /** The {@link WorldGenLevel} side of the virtual level. */
    final class View implements WorldGenLevel {
        @Nullable
        private PlacementContext context;

        // Blocks and fluids.

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blockState(pos);
        }

        @Override
        public boolean isEmptyBlock(BlockPos pos) {
            return isAir(pos.getX(), pos.getY(), pos.getZ());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return blockState(pos).getFluidState();
        }

        @Override
        public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
            return predicate.test(blockState(pos));
        }

        @Override
        public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
            return predicate.test(blockState(pos).getFluidState());
        }

        @Override
        public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
            place(pos, state);
            return true;
        }

        @Override
        public boolean setBlock(BlockPos pos, BlockState state, int flags) {
            place(pos, state);
            return true;
        }

        @Override
        public boolean removeBlock(BlockPos pos, boolean isMoving) {
            remove(pos);
            return true;
        }

        @Override
        public boolean destroyBlock(BlockPos pos, boolean dropBlock, @Nullable Entity entity, int recursionLeft) {
            remove(pos);
            return true;
        }

        @Override
        public boolean destroyBlock(BlockPos pos, boolean dropBlock) {
            remove(pos);
            return true;
        }

        @Override
        public boolean destroyBlock(BlockPos pos, boolean dropBlock, @Nullable Entity entity) {
            remove(pos);
            return true;
        }

        @Override
        @Nullable
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public <T extends BlockEntity> Optional<T> getBlockEntity(BlockPos pos, BlockEntityType<T> type) {
            return Optional.empty();
        }

        @Override
        public boolean ensureCanWrite(BlockPos pos) {
            return true;
        }

        @Override
        public void setCurrentlyGenerating(@Nullable Supplier<String> currentlyGenerating) {
        }

        // Heights.

        @Override
        public int getHeight(Heightmap.Types type, int x, int z) {
            return height(type, x, z);
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getMinBuildHeight() {
            return minY;
        }

        @Override
        public int getSeaLevel() {
            return seaLevel;
        }

        // The world.

        @Override
        public long getSeed() {
            return seed;
        }

        @Override
        public Holder<Biome> getBiome(BlockPos pos) {
            return terrain.biome(pos.getX(), pos.getY(), pos.getZ());
        }

        @Override
        public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
            return terrain.biome(QuartPos.toBlock(quartX), QuartPos.toBlock(quartY), QuartPos.toBlock(quartZ));
        }

        @Override
        public Holder<Biome> getUncachedNoiseBiome(int quartX, int quartY, int quartZ) {
            return getNoiseBiome(quartX, quartY, quartZ);
        }

        @Override
        public RegistryAccess registryAccess() {
            return registries;
        }

        @Override
        public FeatureFlagSet enabledFeatures() {
            return FeatureFlags.DEFAULT_FLAGS;
        }

        @Override
        public DimensionType dimensionType() {
            return dimensionType;
        }

        @Override
        public RandomSource getRandom() {
            if (random == null) {
                random = RandomSource.create(seed);
            }
            return random;
        }

        @Override
        public boolean isClientSide() {
            return false;
        }

        @Override
        public int getSkyDarken() {
            return 0;
        }

        @Override
        public long nextSubTickCount() {
            return 0L;
        }

        // Daylight everywhere (crops in village farms check it to survive).

        @Override
        public int getRawBrightness(BlockPos pos, int amount) {
            return Math.max(0, 15 - amount);
        }

        @Override
        public int getMaxLocalRawBrightness(BlockPos pos) {
            return 15;
        }

        @Override
        public int getMaxLocalRawBrightness(BlockPos pos, int amount) {
            return Math.max(0, 15 - amount);
        }

        @Override
        public int getBrightness(LightLayer lightType, BlockPos pos) {
            return 15;
        }

        @Override
        public boolean canSeeSky(BlockPos pos) {
            return true;
        }

        // Chunks.

        @Override
        public ChunkAccess getChunk(int x, int z, ChunkStatus requiredStatus, boolean nonnull) {
            return chunk();
        }

        @Override
        public ChunkAccess getChunk(BlockPos pos) {
            return chunk();
        }

        @Override
        public ChunkAccess getChunk(int chunkX, int chunkZ) {
            return chunk();
        }

        @Override
        public ChunkAccess getChunk(int x, int z, ChunkStatus requiredStatus) {
            return chunk();
        }

        @Override
        public boolean hasChunk(int chunkX, int chunkZ) {
            // Every chunk is there to read (features of mods check before they look around).
            return true;
        }

        // No entities.

        @Override
        public ServerLevel getLevel() {
            // Entities (a structure's mobs) need a real level. Pieces spawn them after placing their blocks.
            throw new NoEntities();
        }

        @Override
        public List<Entity> getEntities(@Nullable Entity entity, AABB area, Predicate<? super Entity> predicate) {
            return List.of();
        }

        @Override
        public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> entityTypeTest, AABB bounds,
                                                      Predicate<? super T> predicate) {
            return List.of();
        }

        @Override
        public List<Entity> getEntities(@Nullable Entity entity, AABB area) {
            return List.of();
        }

        @Override
        public <T extends Entity> List<T> getEntitiesOfClass(Class<T> entityClass, AABB area, Predicate<? super T> filter) {
            return List.of();
        }

        @Override
        public <T extends Entity> List<T> getEntitiesOfClass(Class<T> entityClass, AABB area) {
            return List.of();
        }

        @Override
        public List<? extends Player> players() {
            return List.of();
        }

        // Ticks, sounds, particles and events: nothing to do.

        @Override
        public void scheduleTick(BlockPos pos, Block block, int delay, TickPriority priority) {
        }

        @Override
        public void scheduleTick(BlockPos pos, Block block, int delay) {
        }

        @Override
        public void scheduleTick(BlockPos pos, Fluid fluid, int delay, TickPriority priority) {
        }

        @Override
        public void scheduleTick(BlockPos pos, Fluid fluid, int delay) {
        }

        @Override
        public void blockUpdated(BlockPos pos, Block block) {
        }

        @Override
        public void gameEvent(GameEvent event, Vec3 position, GameEvent.Context context) {
        }

        @Override
        public void gameEvent(@Nullable Entity entity, GameEvent event, Vec3 position) {
        }

        @Override
        public void gameEvent(@Nullable Entity entity, GameEvent event, BlockPos pos) {
        }

        @Override
        public void gameEvent(GameEvent event, BlockPos pos, GameEvent.Context context) {
        }

        @Override
        public void playSound(@Nullable Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume,
                              float pitch) {
        }

        @Override
        public void playSound(@Nullable Player player, BlockPos pos, SoundEvent sound, SoundSource source) {
        }

        @Override
        public void levelEvent(@Nullable Player player, int type, BlockPos pos, int data) {
        }

        @Override
        public void levelEvent(int type, BlockPos pos, int data) {
        }

        @Override
        public void addParticle(ParticleOptions particleData, double x, double y, double z, double xSpeed, double ySpeed,
                                double zSpeed) {
        }

        // Unsupported: the feature is skipped.

        @Override
        public LevelTickAccess<Block> getBlockTicks() {
            throw unsupported("getBlockTicks");
        }

        @Override
        public LevelTickAccess<Fluid> getFluidTicks() {
            throw unsupported("getFluidTicks");
        }

        @Override
        public LevelData getLevelData() {
            throw unsupported("getLevelData");
        }

        @Override
        public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) {
            throw unsupported("getCurrentDifficultyAt");
        }

        @Override
        @Nullable
        public MinecraftServer getServer() {
            // Features of terrain mods load their templates through it (ReTerraForged's trees). Null on a client
            // generating for a remote server: such features fail and are skipped there.
            return Platform.INSTANCE.currentServer();
        }

        @Override
        public ChunkSource getChunkSource() {
            throw unsupported("getChunkSource");
        }

        @Override
        public long dayTime() {
            throw unsupported("dayTime");
        }

        @Override
        public BiomeManager getBiomeManager() {
            throw unsupported("getBiomeManager");
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            throw unsupported("getShade");
        }

        @Override
        public LevelLightEngine getLightEngine() {
            throw unsupported("getLightEngine");
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver colorResolver) {
            throw unsupported("getBlockTint");
        }

        @Override
        public WorldBorder getWorldBorder() {
            throw unsupported("getWorldBorder");
        }

        @Override
        @Nullable
        public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
            throw unsupported("getChunkForCollisions");
        }

        @Override
        public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB collisionBox) {
            throw unsupported("getEntityCollisions");
        }

        @Override
        public String toString() {
            return "VirtualLevel";
        }

        /**
         * Runs one placed feature here, catching what it throws at the feature itself: the feature around it (a patch
         * around its flower) carries on, and hooks of other mods that wrap every placement and log each failure
         * (Structure Essentials) never see it. A feature that never works here is left out after a few tries.
         */
        boolean placeFeature(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos) {
            FailingFeatures.Record record = FailingFeatures.get(feature);
            if (record != null && record.leftOut()) {
                return false;
            }
            try {
                return placements.place(feature, context, random, pos, each -> tryFeature(feature, context, random, each));
            } catch (NoEntities e) {
                return true;
            } catch (RuntimeException e) {
                // A placement rule of a mod: without it there is no telling where the feature goes.
                failures++;
                FailingFeatures.failed(feature, registries, e);
                return false;
            }
        }

        /** One of the tries of a feature: what it throws must not cost the feature the tries after it (a patch its other flowers). */
        private boolean tryFeature(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos) {
            FailingFeatures.Record record = FailingFeatures.get(feature);
            if (record != null && record.leftOut()) {
                return false;
            }
            try {
                boolean placed = placements.placeAt(feature, context, random, pos);
                if (placed && record != null) {
                    // Only a placement counts: a try its filters turned away proves nothing.
                    record.worked();
                }
                return placed;
            } catch (NoEntities e) {
                // Its blocks are placed; only the entity it spawns is missing.
                return true;
            } catch (RuntimeException e) {
                failures++;
                FailingFeatures.failed(feature, registries, e);
                return false;
            }
        }

        VirtualLevel virtual() {
            return VirtualLevel.this;
        }

        PlacementContext context(ChunkGenerator generator) {
            if (context == null || context.generator() != generator) {
                context = new PlacementContext(this, generator, Optional.empty());
            }
            return context;
        }

        DiscreteVoxelShape settleTree(BoundingBox box, Set<BlockPos> logs, Set<BlockPos> decorations, Set<BlockPos> roots) {
            return leaves.settle(box, logs, decorations, roots);
        }

        int failures() {
            return failures;
        }
    }
}
