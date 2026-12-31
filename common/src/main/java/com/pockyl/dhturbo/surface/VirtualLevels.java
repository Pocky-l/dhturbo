package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

import java.util.Set;

/** Tells the pretend worlds features and structures are placed on apart from real ones (for hooks into vanilla). */
public final class VirtualLevels {
    /** Seeded anew for each use, see {@link #randomAt}. */
    private static final ThreadLocal<RandomSource> RANDOM = ThreadLocal.withInitial(() -> RandomSource.create(0));

    private VirtualLevels() {
    }

    public static boolean is(Object level) {
        return level instanceof VirtualLevel.View;
    }

    /** Places a feature on a virtual level ({@link #is}), catching its failure there. */
    public static boolean placeFeature(WorldGenLevel level, PlacedFeature feature, PlacementContext context, RandomSource random,
                                       BlockPos pos) {
        return ((VirtualLevel.View) level).placeFeature(feature, context, random, pos);
    }

    /** The context of a feature placed directly on a virtual level ({@link #is}); it never changes, so one is enough. */
    public static PlacementContext context(WorldGenLevel level, ChunkGenerator generator) {
        return ((VirtualLevel.View) level).context(generator);
    }

    /** What {@code StructurePlaceSettings.getRandom} makes for a position. Only valid until the next call on this thread. */
    public static RandomSource randomAt(BlockPos pos) {
        RandomSource random = RANDOM.get();
        random.setSeed(Mth.getSeed(pos));
        return random;
    }

    /** Finishes a tree grown on a virtual level: {@link TreeLeaves#settle}. */
    public static DiscreteVoxelShape settleTree(LevelAccessor level, BoundingBox box, Set<BlockPos> logs, Set<BlockPos> decorations,
                                                Set<BlockPos> roots) {
        return ((VirtualLevel.View) level).settleTree(box, logs, decorations, roots);
    }

    /** Placed features that failed on a level from {@link #flat} so far. */
    public static int failures(WorldGenLevel level) {
        return ((VirtualLevel.View) level).failures();
    }

    /** The same level, running disks and ore veins like worlds whose data packs shape the ground ({@link GroundFeatures}). */
    public static WorldGenLevel shapingGround(WorldGenLevel level, int minX, int minZ, int size) {
        VirtualLevel virtual = ((VirtualLevel.View) level).virtual();
        virtual.useGroundFeatures(new GroundFeatures(virtual, new GroundFeatures.Reaches(level.registryAccess()), 1, minX, minZ, size, size));
        return level;
    }

    /** A virtual level of flat grass with its ground (first air) at {@code ground}, all of one biome. */
    public static WorldGenLevel flat(int ground, Holder<Biome> biome, long seed, int minY, int height, RegistryAccess registries,
                                     DimensionType dimensionType) {
        VirtualLevel.Terrain terrain = new VirtualLevel.Terrain() {
            @Override
            public int ground(int x, int z) {
                return ground;
            }

            @Override
            public BlockState top(int x, int z) {
                return Blocks.GRASS_BLOCK.defaultBlockState();
            }

            @Override
            public Holder<Biome> biome(int x, int y, int z) {
                return biome;
            }
        };
        return new VirtualLevel(terrain, seed, minY, height, ground - 1, registries, dimensionType).view;
    }
}
