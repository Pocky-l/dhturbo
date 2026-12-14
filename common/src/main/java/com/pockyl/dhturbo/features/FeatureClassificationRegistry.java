package com.pockyl.dhturbo.features;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.feature.AbstractHugeMushroomFeature;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.HugeMushroomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomBooleanFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.RandomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.SimpleRandomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Recursively classifies {@link PlacedFeature} and {@link ConfiguredFeature} graphs
 * using configuration inspection, feature class hierarchy, and registry/mod heuristics
 * with cycle detection. Never relies solely on {@code instanceof TreeFeature}.
 */
public final class FeatureClassificationRegistry {
    private static final int MAX_DEPTH = 16;

    private FeatureClassificationRegistry() {
    }

    public static Set<FeatureCategory> classify(PlacedFeature placed) {
        EnumSet<FeatureCategory> out = EnumSet.noneOf(FeatureCategory.class);
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        classifyPlaced(placed, 0, visited, out);
        if (out.isEmpty()) {
            out.add(FeatureCategory.UNKNOWN);
        }
        return out;
    }

    private static void classifyPlaced(PlacedFeature placed, int depth, Set<Object> visited, EnumSet<FeatureCategory> out) {
        if (placed == null || depth > MAX_DEPTH || !visited.add(placed)) {
            return;
        }
        Holder<ConfiguredFeature<?, ?>> configured = placed.feature();
        if (configured != null && configured.isBound()) {
            classifyConfigured(configured.value(), depth + 1, visited, out);
        }
    }

    private static void classifyConfigured(ConfiguredFeature<?, ?> cf, int depth, Set<Object> visited, EnumSet<FeatureCategory> out) {
        if (cf == null || depth > MAX_DEPTH || !visited.add(cf)) {
            return;
        }
        Feature<?> feature = cf.feature();
        FeatureConfiguration config = cf.config();

        if (config instanceof RandomFeatureConfiguration rfc) {
            for (var weighted : rfc.features) {
                classifyPlaced(weighted.feature.value(), depth + 1, visited, out);
            }
            if (rfc.defaultFeature != null && rfc.defaultFeature.isBound()) {
                classifyPlaced(rfc.defaultFeature.value(), depth + 1, visited, out);
            }
            return;
        }
        if (config instanceof RandomBooleanFeatureConfiguration rbc) {
            if (rbc.featureTrue.isBound()) classifyPlaced(rbc.featureTrue.value(), depth + 1, visited, out);
            if (rbc.featureFalse.isBound()) classifyPlaced(rbc.featureFalse.value(), depth + 1, visited, out);
            return;
        }
        if (config instanceof SimpleRandomFeatureConfiguration src) {
            for (Holder<PlacedFeature> h : src.features) {
                if (h.isBound()) classifyPlaced(h.value(), depth + 1, visited, out);
            }
            return;
        }

        if (feature instanceof TreeFeature || config instanceof TreeConfiguration) {
            out.add(FeatureCategory.TREE);
            return;
        }
        if (feature instanceof AbstractHugeMushroomFeature || config instanceof HugeMushroomFeatureConfiguration) {
            out.add(FeatureCategory.GIANT_MUSHROOM);
            return;
        }
        if (config instanceof OreConfiguration) {
            out.add(FeatureCategory.UNDERGROUND);
            return;
        }
        if (config instanceof GeodeConfiguration) {
            out.add(FeatureCategory.GEOLOGICAL);
            return;
        }

        // Heuristic classification by Feature registry key & class name (supports Branched, Regions Unexplored, Terralith, etc.)
        ResourceLocation key = BuiltInRegistries.FEATURE.getKey(feature);
        String id = key != null ? key.toString().toLowerCase(java.util.Locale.ROOT) : "";
        String cls = feature.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        String combined = id + " " + cls;

        if (combined.contains("glowshroom") || combined.contains("jellyshroom")
                || combined.contains("largeamaranita") || combined.contains("giganticamaranita")) {
            out.add(FeatureCategory.GIANT_MUSHROOM);
        } else if (combined.contains("lacugrove") || combined.contains("lucernia")
                || combined.contains("tenanea") && !combined.contains("bush")
                || combined.contains("static_tree") || combined.contains("branched") || combined.contains("tree")
                || combined.contains("redwood") || combined.contains("baobab") || combined.contains("willow")
                || combined.contains("cypress") || combined.contains("palm") || combined.contains("sequoia")) {
            out.add(FeatureCategory.TREE);
        } else if (combined.contains("shrub") || combined.contains("bush")) {
            out.add(FeatureCategory.SHRUB);
        } else if (combined.contains("mushroom") || combined.contains("fungus") || combined.contains("fungi")) {
            out.add(FeatureCategory.GIANT_MUSHROOM);
        } else if (combined.contains("canopy") || combined.contains("vine") || combined.contains("hanging")) {
            out.add(FeatureCategory.CANOPY);
        } else if (combined.contains("kelp") || combined.contains("seagrass") || combined.contains("coral") || combined.contains("lily") || combined.contains("aquatic")) {
            out.add(FeatureCategory.AQUATIC_VEGETATION);
        } else if (combined.contains("grass") || combined.contains("flower") || combined.contains("fern") || combined.contains("patch") || combined.contains("bamboo") || combined.contains("flora")) {
            out.add(FeatureCategory.GROUND_VEGETATION);
        } else if (combined.contains("snow") || combined.contains("ice") || combined.contains("freeze")) {
            out.add(FeatureCategory.SNOW_ICE);
        } else if (combined.contains("rock") || combined.contains("boulder") || combined.contains("spire") || combined.contains("spike") || combined.contains("basalt") || combined.contains("geode") || combined.contains("dripstone")) {
            out.add(FeatureCategory.GEOLOGICAL);
        } else if (combined.contains("lake") || combined.contains("spring") || combined.contains("delta") || combined.contains("disk") || combined.contains("crater")) {
            out.add(FeatureCategory.TERRAIN_MODIFICATION);
        } else if (combined.contains("cave") || combined.contains("monster_room") || combined.contains("fossil") || combined.contains("sculk")) {
            out.add(FeatureCategory.UNDERGROUND);
        } else if (combined.contains("entity") || combined.contains("beehive") || combined.contains("spawner")) {
            out.add(FeatureCategory.ENTITY_DEPENDENT);
        } else {
            out.add(FeatureCategory.UNKNOWN);
        }
    }
}
