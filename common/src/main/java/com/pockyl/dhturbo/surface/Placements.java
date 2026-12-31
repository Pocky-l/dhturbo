package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.DiskFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter;
import net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.NoiseBasedCountPlacement;
import net.minecraft.world.level.levelgen.placement.NoiseThresholdCountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.RepeatingPlacement;

import java.util.ArrayList;
import java.util.List;

/**
 * Placed features on a virtual level: what {@code FeaturePlacer} does, without its lists of positions for every
 * modifier (a patch of grass places its feature 32 to 96 times).
 * <p>
 * The random is used in exactly vanilla's order: a modifier works out all its positions first, then each goes through all
 * later modifiers and into the feature before the next one. Modifiers this class does not know (those of mods) are asked
 * for their positions as in vanilla.
 */
final class Placements {

    private final VirtualLevel level;
    /** Answers of the biome filter for one feature: vanilla hashes the whole feature every time. */
    private final Reference2BooleanOpenHashMap<Holder<Biome>> grows = new Reference2BooleanOpenHashMap<>();
    private PlacedFeature growing;
    /** {@link #settled} of the feature being placed. */
    private int settled = Integer.MAX_VALUE;
    private PlacedFeature settling;
    private int settlingFrom;

    Placements(VirtualLevel level) {
        this.level = level;
    }

    /** What happens at a position that passed all modifiers. */
    @FunctionalInterface
    interface Placer {
        /** @return whether something was placed */
        boolean at(BlockPos pos);
    }

    /** The feature itself at a position that passed all modifiers. */
    boolean placeAt(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos) {
        Feature placed = feature.feature().value();
        GroundFeatures ground = level.groundFeatures();
        if (ground != null) {
            if (placed instanceof DiskFeature disk) {
                return ground.disk(disk, random, pos);
            }
            if (placed.getClass() == OreFeature.class) {
                return ground.vein((OreFeature) placed, random, pos);
            }
            if (ground.tooDeep(pos)) {
                return false;
            }
        }
        return placed.place(context.getLevel(), context.generator(), random, pos);
    }

    boolean place(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos, Placer placer) {
        GroundFeatures ground = level.groundFeatures();
        if (ground == null) {
            return place(feature.placement(), 0, context, random, pos, placer);
        }
        int before = settled;
        if (feature != settling) {
            settling = feature;
            settlingFrom = settled(feature);
        }
        settled = settlingFrom;
        try {
            return place(feature.placement(), 0, context, random, pos, placer);
        } finally {
            settled = before;
        }
    }

    /**
     * For a feature that puts one certain block: from which modifier on its place is final and chance has no say, so that
     * places between the columns a tile shows can be left there. {@code Integer.MAX_VALUE} for all others.
     */
    private static int settled(PlacedFeature feature) {
        if (!(feature.feature().value() instanceof SimpleBlockFeature block)
                || !(block.toPlace().value() instanceof SimpleStateProvider(BlockState state))
                // Wide columns show wood and leaves from anywhere in them.
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
            return Integer.MAX_VALUE;
        }
        List<PlacementModifier> modifiers = feature.placement();
        int from = modifiers.size();
        while (from > 0 && (modifiers.get(from - 1).getClass() == BlockPredicateFilter.class
                || modifiers.get(from - 1).getClass() == BiomeFilter.class)) {
            from--;
        }
        return from;
    }

    private boolean place(List<PlacementModifier> modifiers, int from, PlacementContext context, RandomSource random,
                          BlockPos start, Placer placer) {
        BlockPos pos = start;
        for (int i = from; i < modifiers.size(); i++) {
            if (i >= settled && level.groundFeatures().between(pos)) {
                return false;
            }
            PlacementModifier modifier = modifiers.get(i);
            Class<?> type = modifier.getClass();
            int next = i + 1;
            if (type == BiomeFilter.class && context.topFeature().isPresent()) {
                if (!grows(context, pos)) {
                    return false;
                }
            } else if (modifier instanceof PlacementFilter filter) {
                if (!filter.shouldPlace(context, random, pos)) {
                    return false;
                }
            } else if (type == InSquarePlacement.class) {
                int x = random.nextInt(16) + pos.getX();
                int z = random.nextInt(16) + pos.getZ();
                pos = new BlockPos(x, pos.getY(), z);
            } else if (modifier instanceof HeightmapPlacement(Heightmap.Types heightmap)) {
                int y = context.getHeight(heightmap, pos.getX(), pos.getZ());
                if (y <= context.getMinY()) {
                    return false;
                }
                pos = new BlockPos(pos.getX(), y, pos.getZ());
            } else if (repeats(type) && modifier instanceof RepeatingPlacement repeating) {
                int count = repeating.count(random, pos);
                boolean placed = false;
                for (int n = 0; n < count; n++) {
                    placed |= place(modifiers, next, context, random, pos, placer);
                }
                return placed;
            } else if (modifier instanceof CountOnEveryLayerPlacement(IntProvider layers)) {
                boolean placed = false;
                for (BlockPos each : everyLayer(layers, random, pos)) {
                    placed |= place(modifiers, next, context, random, each, placer);
                }
                return placed;
            } else {
                List<BlockPos> positions = new ArrayList<>();
                modifier.modify(context, random, pos, positions::add);
                boolean placed = false;
                for (BlockPos each : positions) {
                    placed |= place(modifiers, next, context, random, each, placer);
                }
                return placed;
            }
        }
        return (modifiers.size() < settled || !level.groundFeatures().between(pos)) && placer.at(pos);
    }

    /** Modifiers that hand on their position a number of times; a mod's own may do more than that. */
    private static boolean repeats(Class<?> type) {
        return type == CountPlacement.class || type == NoiseThresholdCountPlacement.class || type == NoiseBasedCountPlacement.class;
    }

    private boolean grows(PlacementContext context, BlockPos pos) {
        PlacedFeature feature = context.topFeature().orElseThrow();
        if (feature != growing) {
            grows.clear();
            growing = feature;
        }
        Holder<Biome> biome = context.getLevel().getBiome(pos);
        if (grows.containsKey(biome)) {
            return grows.getBoolean(biome);
        }
        boolean result = context.generator().getBiomeGenerationSettings(biome).hasFeature(feature);
        grows.put(biome, result);
        return result;
    }

    /** {@code CountOnEveryLayerPlacement.modify}: tries on the highest floor of the chunk, then on the next one below... */
    private List<BlockPos> everyLayer(IntProvider count, RandomSource random, BlockPos pos) {
        List<BlockPos> positions = new ArrayList<>();
        boolean found = true;
        for (int layer = 0; found; layer++) {
            found = false;
            // Drawn anew for every comparison, as vanilla does it.
            for (int n = 0; n < count.sample(random); n++) {
                int x = random.nextInt(16) + pos.getX();
                int z = random.nextInt(16) + pos.getZ();
                int y = level.floor(x, level.height(Heightmap.Types.MOTION_BLOCKING, x, z), z, layer);
                if (y != Integer.MAX_VALUE) {
                    positions.add(new BlockPos(x, y, z));
                    found = true;
                }
            }
        }
        return positions;
    }
}
