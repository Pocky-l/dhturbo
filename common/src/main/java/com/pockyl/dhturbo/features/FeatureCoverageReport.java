package com.pockyl.dhturbo.features;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/**
 * Diagnostic coverage report summarizing discovered biomes, categories, and any UNKNOWN features
 * routed to fallback/refinement.
 */
public record FeatureCoverageReport(
        int totalBiomes,
        int totalPlacedFeatures,
        Map<FeatureCategory, Integer> categoryCounts,
        List<ResourceLocation> unknownFeatures
) {
}
