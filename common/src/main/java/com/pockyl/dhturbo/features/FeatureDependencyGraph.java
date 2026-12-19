package com.pockyl.dhturbo.features;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks ordering dependencies across {@link FeatureExecutionPlan.Entry} items within a decoration step.
 */
public final class FeatureDependencyGraph {
    public List<FeatureExecutionPlan.Entry> orderedForStep(List<FeatureExecutionPlan.Entry> entries, int stepIndex) {
        List<FeatureExecutionPlan.Entry> out = new ArrayList<>();
        for (FeatureExecutionPlan.Entry e : entries) {
            if (e.stepIndex() == stepIndex) {
                out.add(e);
            }
        }
        return out;
    }
}
