package com.pockyl.dhturbo.dh;

/**
 * Multi-resolution LOD composition policy keyed by LOD column width in blocks.
 */
public enum MultiResLodPolicy {
    REAL_GEOMETRY_EXACT,
    REAL_GEOMETRY_SIMPLIFIED,
    REAL_GEOMETRY_AGGREGATED,
    DETERMINISTIC_PROTOTYPE_OR_REPLAY,
    CANOPY_AND_VERTICAL_PROFILES,
    FOREST_COVERAGE_AND_DOMINANT_MATERIALS,
    SPATIAL_STATISTICS_ADAPTIVE;

    public static MultiResLodPolicy forColumnWidth(int spacingBlocks) {
        if (spacingBlocks <= 1) return REAL_GEOMETRY_EXACT;
        if (spacingBlocks <= 2) return REAL_GEOMETRY_SIMPLIFIED;
        if (spacingBlocks <= 4) return REAL_GEOMETRY_AGGREGATED;
        if (spacingBlocks <= 8) return DETERMINISTIC_PROTOTYPE_OR_REPLAY;
        if (spacingBlocks <= 16) return CANOPY_AND_VERTICAL_PROFILES;
        if (spacingBlocks <= 32) return FOREST_COVERAGE_AND_DOMINANT_MATERIALS;
        return SPATIAL_STATISTICS_ADAPTIVE;
    }
}
