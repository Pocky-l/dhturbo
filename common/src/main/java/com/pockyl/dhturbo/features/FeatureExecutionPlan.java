package com.pockyl.dhturbo.features;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Per-biome execution plan preserving exact {@link GenerationStep.Decoration} steps and
 * original feature indices so selective replay never shifts RNG state.
 */
public final class FeatureExecutionPlan {
    public record Entry(
            int stepIndex,
            GenerationStep.Decoration step,
            int featureIndex,
            ResourceLocation placedId,
            PlacedFeature placedFeature,
            Set<FeatureCategory> categories,
            boolean supportsVirtualReplay
    ) {}

    private final Map<ResourceLocation, List<Entry>> byBiome;
    private final Map<FeatureCategory, Integer> categoryCounts;

    public FeatureExecutionPlan(Map<ResourceLocation, List<Entry>> byBiome) {
        this.byBiome = Collections.unmodifiableMap(byBiome);
        EnumMap<FeatureCategory, Integer> counts = new EnumMap<>(FeatureCategory.class);
        for (FeatureCategory c : FeatureCategory.values()) {
            counts.put(c, 0);
        }
        for (List<Entry> list : byBiome.values()) {
            for (Entry e : list) {
                for (FeatureCategory c : e.categories()) {
                    counts.put(c, counts.get(c) + 1);
                }
            }
        }
        this.categoryCounts = Collections.unmodifiableMap(counts);
    }

    public List<Entry> entriesForBiome(ResourceLocation biomeId) {
        return byBiome.getOrDefault(biomeId, List.of());
    }

    public Map<ResourceLocation, List<Entry>> allBiomes() {
        return byBiome;
    }

    public Map<FeatureCategory, Integer> categoryCounts() {
        return categoryCounts;
    }
}
