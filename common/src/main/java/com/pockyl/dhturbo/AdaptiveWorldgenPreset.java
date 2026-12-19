package com.pockyl.dhturbo;

/**
 * Adaptive Worldgen presets balancing fidelity, refinement frequency, and throughput.
 */
public enum AdaptiveWorldgenPreset {
    PERFORMANCE(true, false, 16, true, true),
    BALANCED(true, true, 32, true, true),
    VISUAL(true, true, 64, true, true),
    EXACT_VALIDATION(false, true, 0, false, false);

    public final boolean adaptiveTerrain;
    public final boolean exactRefinement;
    public final int prototypeVariants;
    public final boolean sparseGpuSampling;
    public final boolean deduplicateRequests;

    AdaptiveWorldgenPreset(
            boolean adaptiveTerrain,
            boolean exactRefinement,
            int prototypeVariants,
            boolean sparseGpuSampling,
            boolean deduplicateRequests
    ) {
        this.adaptiveTerrain = adaptiveTerrain;
        this.exactRefinement = exactRefinement;
        this.prototypeVariants = prototypeVariants;
        this.sparseGpuSampling = sparseGpuSampling;
        this.deduplicateRequests = deduplicateRequests;
    }
}
