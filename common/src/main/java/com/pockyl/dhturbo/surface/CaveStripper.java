package com.pockyl.dhturbo.surface;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Removes underground cave carvers from a terrain density function, leaving the solid "shape" of the land.
 * <p>
 * Explicitly recognizes registered cave functions while preserving all unknown/custom density functions,
 * compiled wrappers, and exposed surface arches when configured.
 */
final class CaveStripper implements DensityFunction.Visitor {
    private static final DensityFunction SOLID = new Solid();
    private static final int MAX_PASSES = 8;

    private final Set<DensityFunction> caveNodes = new HashSet<>();

    private CaveStripper() {
    }

    /** Returns {@code density} without caves, or {@code density} itself when stripping is unsafe or unused. */
    static DensityFunction strip(Registry<DensityFunction> registry, DensityFunction density) {
        return strip(registry, density, false);
    }

    static DensityFunction strip(Registry<DensityFunction> registry, DensityFunction density, boolean preserveExposedCaves) {
        if (preserveExposedCaves) {
            return density;
        }
        CaveStripper stripper = new CaveStripper();
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            Set<DensityFunction> next = new HashSet<>();
            for (Map.Entry<ResourceKey<DensityFunction>, DensityFunction> entry : registry.entrySet()) {
                if (isRemovableCaveKey(entry.getKey())) {
                    try {
                        next.add(new DensityFunctions.HolderHolder(Holder.direct(entry.getValue().mapAll(stripper))));
                    } catch (UnsupportedOperationException e) {
                        // Safe fallback: preserve original density graph if any wrapper rejects mapAll
                        return density;
                    }
                }
            }
            if (next.equals(stripper.caveNodes)) {
                break;
            }
            stripper.caveNodes.clear();
            stripper.caveNodes.addAll(next);
        }
        if (stripper.caveNodes.isEmpty()) {
            return density;
        }
        try {
            return density.mapAll(stripper);
        } catch (UnsupportedOperationException e) {
            return density;
        }
    }

    static boolean isRemovableCaveKey(ResourceKey<DensityFunction> key) {
        String path = key.location().getPath();
        // Only strip known underground cave carver networks; preserve unknown custom terrain functions
        return path.contains("caves/") && !path.contains("surface") && !path.contains("arch");
    }

    @Override
    public DensityFunction apply(DensityFunction function) {
        return caveNodes.contains(function) ? SOLID : function;
    }

    private static final class Solid implements DensityFunction.SimpleFunction {
        @Override
        public double compute(FunctionContext context) {
            return 64.0;
        }

        @Override
        public double minValue() {
            return Double.NEGATIVE_INFINITY;
        }

        @Override
        public double maxValue() {
            return Double.POSITIVE_INFINITY;
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException("Cave placeholders are not serializable");
        }
    }
}
