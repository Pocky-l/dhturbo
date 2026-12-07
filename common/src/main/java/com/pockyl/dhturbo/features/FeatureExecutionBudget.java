package com.pockyl.dhturbo.features;

/**
 * Per-region time and feature-count budget for deterministic replay.
 */
public final class FeatureExecutionBudget {
    private final int maxFeatures;
    private final long maxNanos;
    private final long startNanos;
    private int executed;

    public FeatureExecutionBudget(int maxFeatures, long maxMillis) {
        this.maxFeatures = maxFeatures;
        this.maxNanos = maxMillis * 1_000_000L;
        this.startNanos = System.nanoTime();
    }

    public boolean tryConsume() {
        if (executed >= maxFeatures) {
            return false;
        }
        if (System.nanoTime() - startNanos > maxNanos) {
            return false;
        }
        executed++;
        return true;
    }

    public int executedCount() {
        return executed;
    }
}
