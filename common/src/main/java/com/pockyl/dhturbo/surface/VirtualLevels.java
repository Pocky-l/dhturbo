package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

import java.util.Set;

/** Tells the pretend worlds features and structures are placed on apart from real ones (for hooks into vanilla). */
public final class VirtualLevels {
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

    /** Finishes a tree grown on a virtual level: {@link TreeLeaves#settle}. */
    public static DiscreteVoxelShape settleTree(LevelAccessor level, BoundingBox box, Set<BlockPos> logs, Set<BlockPos> decorations,
                                                Set<BlockPos> roots) {
        return ((VirtualLevel.View) level).settleTree(box, logs, decorations, roots);
    }

    /** Placed features that failed on a level from {@link #flat} so far. */
    public static int failures(WorldGenLevel level) {
        return ((VirtualLevel.View) level).failures();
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
