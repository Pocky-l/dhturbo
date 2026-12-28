package com.pockyl.dhturbo.terrain;

import com.pockyl.dhturbo.compat.C2me;
import com.pockyl.dhturbo.surface.NoiseWiring;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Safely resolves an uncompiled {@link NoiseRouter} and {@link DensityFunction} graph,
 * handling C2ME / SuperChunk compiled wrappers without losing unknown custom functions.
 */
public final class DensityFunctionResolver {
    private DensityFunctionResolver() {
    }

    public static NoiseRouter resolveUncompiledRouter(RandomState state, NoiseGeneratorSettings settings, long seed) {
        NoiseRouter router = C2me.router(state, settings, seed);
        if (isCompiledWrapper(router.finalDensity())) {
            return NoiseWiring.wire(state, settings, seed);
        }
        return router;
    }

    public static DensityFunction safeMapAll(DensityFunction root, DensityFunction.Visitor visitor,
                                             RandomState state, NoiseGeneratorSettings settings, long seed) {
        try {
            return root.mapAll(visitor);
        } catch (UnsupportedOperationException e) {
            NoiseRouter fallback = NoiseWiring.wire(state, settings, seed);
            return fallback.finalDensity().mapAll(visitor);
        }
    }

    public static boolean isCompiledWrapper(DensityFunction fn) {
        if (fn == null) {
            return false;
        }
        String name = fn.getClass().getName();
        return name.contains("ishland.c2me.") && name.contains("CompiledDensityFunction");
    }
}
