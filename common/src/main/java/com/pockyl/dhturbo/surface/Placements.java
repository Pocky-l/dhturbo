package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.NoiseBasedCountPlacement;
import net.minecraft.world.level.levelgen.placement.NoiseThresholdCountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

import com.pockyl.dhturbo.compat.StreamsReflowing;
import com.pockyl.dhturbo.mixin.CountOnEveryLayerPlacementAccessor;
import com.pockyl.dhturbo.mixin.HeightmapPlacementAccessor;
import com.pockyl.dhturbo.mixin.PlacementFilterInvoker;
import com.pockyl.dhturbo.mixin.RepeatingPlacementInvoker;

import java.util.ArrayList;
import java.util.List;

/**
 * Placed features on a virtual level: what {@code PlacedFeature.placeWithContext} does, without a stream per modifier
 * and position (a patch of grass places its feature 32 to 96 times).
 * <p>
 * The random is used in exactly vanilla's order. Its streams hand every position through all later modifiers and into
 * the feature before the next one is made, so this walks depth first; only {@code count_on_every_layer} works out all
 * its positions first. Modifiers this class does not know (those of mods) are asked for their stream as in vanilla.
 */
final class Placements {
    private final VirtualLevel level;
    /** Answers of the biome filter for one feature: vanilla hashes the whole feature every time. */
    private final Reference2BooleanOpenHashMap<Holder<Biome>> grows = new Reference2BooleanOpenHashMap<>();
    private PlacedFeature growing;

    Placements(VirtualLevel level) {
        this.level = level;
    }

    /** What happens at a position that passed all modifiers. */
    @FunctionalInterface
    interface Placer {
        /** @return whether something was placed */
        boolean at(BlockPos pos);
    }

    boolean place(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos) {
        ConfiguredFeature<?, ?> configured = feature.feature().value();
        return place(feature, context, random, pos, each -> placeConfigured(feature, configured, context, random, each));
    }

    /**
     * {@code ConfiguredFeature.place}, also when another mod hooks into it and asks for the real level before the feature
     * runs: then the feature is placed without that hook. A feature that spawns an entity asks for the level too, but after
     * its blocks, or again without the hook. {@link StreamsReflowing} is known to do more than ask.
     */
    private boolean placeConfigured(PlacedFeature feature, ConfiguredFeature<?, ?> configured, PlacementContext context,
                                    RandomSource random, BlockPos pos) {
        if (StreamsReflowing.INSTALLED || FailingFeatures.hooked(feature)) {
            return placeWithoutHooks(configured, context, random, pos);
        }
        int written = level.placed().written();
        try {
            return configured.place(context.getLevel(), context.generator(), random, pos);
        } catch (VirtualLevel.NoEntities e) {
            if (level.placed().written() != written) {
                throw e;
            }
        }
        boolean placed = placeWithoutHooks(configured, context, random, pos);
        FailingFeatures.foundHooked(feature);
        return placed;
    }

    private static <C extends FeatureConfiguration, F extends Feature<C>> boolean placeWithoutHooks(
            ConfiguredFeature<C, F> configured, PlacementContext context, RandomSource random, BlockPos pos) {
        return configured.feature().place(configured.config(), context.getLevel(), context.generator(), random, pos);
    }

    boolean place(PlacedFeature feature, PlacementContext context, RandomSource random, BlockPos pos, Placer placer) {
        return place(feature.placement(), 0, context, random, pos, placer);
    }

    private boolean place(List<PlacementModifier> modifiers, int from, PlacementContext context, RandomSource random,
                          BlockPos start, Placer placer) {
        BlockPos pos = start;
        for (int i = from; i < modifiers.size(); i++) {
            PlacementModifier modifier = modifiers.get(i);
            Class<?> type = modifier.getClass();
            int next = i + 1;
            if (type == BiomeFilter.class && context.topFeature().isPresent()) {
                if (!grows(context, pos)) {
                    return false;
                }
            } else if (modifier instanceof PlacementFilterInvoker filter) {
                if (!filter.dhturbo$shouldPlace(context, random, pos)) {
                    return false;
                }
            } else if (type == InSquarePlacement.class) {
                int x = random.nextInt(16) + pos.getX();
                int z = random.nextInt(16) + pos.getZ();
                pos = new BlockPos(x, pos.getY(), z);
            } else if (type == HeightmapPlacement.class && modifier instanceof HeightmapPlacementAccessor heightmap) {
                int y = context.getHeight(heightmap.dhturbo$heightmap(), pos.getX(), pos.getZ());
                if (y <= context.getMinBuildHeight()) {
                    return false;
                }
                pos = new BlockPos(pos.getX(), y, pos.getZ());
            } else if (repeats(type) && modifier instanceof RepeatingPlacementInvoker repeating) {
                int count = repeating.dhturbo$count(random, pos);
                boolean placed = false;
                for (int n = 0; n < count; n++) {
                    placed |= place(modifiers, next, context, random, pos, placer);
                }
                return placed;
            } else if (type == CountOnEveryLayerPlacement.class && modifier instanceof CountOnEveryLayerPlacementAccessor layers) {
                boolean placed = false;
                for (BlockPos each : everyLayer(layers.dhturbo$count(), random, pos)) {
                    placed |= place(modifiers, next, context, random, each, placer);
                }
                return placed;
            } else {
                boolean[] placed = {false};
                modifier.getPositions(context, random, pos)
                        .forEach(each -> placed[0] |= place(modifiers, next, context, random, each, placer));
                return placed[0];
            }
        }
        return placer.at(pos);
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

    /** {@code CountOnEveryLayerPlacement.getPositions}: tries on the highest floor of the chunk, then on the next one below... */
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
