package com.pockyl.dhturbo.features;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Scans the final runtime {@link Registries#BIOME} and {@link Registries#PLACED_FEATURE} registries
 * after all Forge {@code BiomeModifier}s and TerraBlender modifications have been applied.
 */
public final class FeatureGraphScanner {
    private FeatureGraphScanner() {
    }

    /** Scan the generator's sorted features once, not the raw biome-local indices. */
    public static boolean canopyCandidate(PlacedFeature placed) {
        // Preserve vanilla vegetation filters. Registry selectors may contain modded children.
        if (placed.getFeatures().noneMatch(c -> {
            var id = net.minecraft.core.registries.BuiltInRegistries.FEATURE.getKey(c.feature());
            return id != null && !"minecraft".equals(id.getNamespace());
        })) return false;
        Set<FeatureCategory> cats = FeatureClassificationRegistry.classify(placed);
        return isVirtualReplayCandidate(GenerationStep.Decoration.VEGETAL_DECORATION, cats)
                && (cats.contains(FeatureCategory.TREE) || cats.contains(FeatureCategory.GIANT_MUSHROOM)
                || cats.contains(FeatureCategory.CANOPY) || cats.contains(FeatureCategory.SHRUB));
    }

    public static ScanResult scan(RegistryAccess registries) {
        Registry<Biome> biomeReg = registries.registryOrThrow(Registries.BIOME);
        Registry<PlacedFeature> placedReg = registries.registryOrThrow(Registries.PLACED_FEATURE);

        Map<ResourceLocation, List<FeatureExecutionPlan.Entry>> byBiome = new LinkedHashMap<>();
        Set<ResourceLocation> unknownFeatures = new LinkedHashSet<>();
        int totalFeatures = 0;

        GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
        for (Map.Entry<ResourceKey<Biome>, Biome> biomeEntry : biomeReg.entrySet()) {
            ResourceLocation biomeId = biomeEntry.getKey().location();
            Biome biome = biomeEntry.getValue();
            List<HolderSet<PlacedFeature>> stepLists = biome.getGenerationSettings().features();
            List<FeatureExecutionPlan.Entry> entries = new ArrayList<>();

            for (int stepIdx = 0; stepIdx < stepLists.size() && stepIdx < steps.length; stepIdx++) {
                GenerationStep.Decoration step = steps[stepIdx];
                HolderSet<PlacedFeature> set = stepLists.get(stepIdx);
                for (int featIdx = 0; featIdx < set.size(); featIdx++) {
                    Holder<PlacedFeature> holder = set.get(featIdx);
                    if (!holder.isBound()) {
                        continue;
                    }
                    PlacedFeature pf = holder.value();
                    ResourceLocation pfId = holder.unwrapKey()
                            .map(ResourceKey::location)
                            .orElseGet(() -> placedReg.getKey(pf));
                    Set<FeatureCategory> cats = FeatureClassificationRegistry.classify(pf);
                    boolean virtualSafe = isVirtualReplayCandidate(step, cats);
                    if (cats.contains(FeatureCategory.UNKNOWN) && pfId != null) {
                        unknownFeatures.add(pfId);
                    }
                    entries.add(new FeatureExecutionPlan.Entry(
                            stepIdx, step, featIdx, pfId, pf, cats, virtualSafe
                    ));
                    totalFeatures++;
                }
            }
            byBiome.put(biomeId, List.copyOf(entries));
        }

        FeatureExecutionPlan plan = new FeatureExecutionPlan(byBiome);
        FeatureCoverageReport report = new FeatureCoverageReport(
                byBiome.size(),
                totalFeatures,
                plan.categoryCounts(),
                List.copyOf(unknownFeatures)
        );
        return new ScanResult(plan, report);
    }

    private static boolean isVirtualReplayCandidate(GenerationStep.Decoration step, Set<FeatureCategory> cats) {
        if (cats.contains(FeatureCategory.ENTITY_DEPENDENT) || cats.contains(FeatureCategory.STRUCTURE)) {
            return false;
        }
        return step == GenerationStep.Decoration.VEGETAL_DECORATION
                || step == GenerationStep.Decoration.SURFACE_STRUCTURES
                || step == GenerationStep.Decoration.TOP_LAYER_MODIFICATION
                || cats.contains(FeatureCategory.TREE)
                || cats.contains(FeatureCategory.GIANT_MUSHROOM)
                || cats.contains(FeatureCategory.SHRUB)
                || cats.contains(FeatureCategory.GROUND_VEGETATION)
                || cats.contains(FeatureCategory.SNOW_ICE);
    }

    public record ScanResult(FeatureExecutionPlan plan, FeatureCoverageReport report) {
    }
}
