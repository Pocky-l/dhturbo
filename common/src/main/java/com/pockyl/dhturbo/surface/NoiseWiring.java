package com.pockyl.dhturbo.surface;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.HashMap;
import java.util.Map;

/**
 * The noise router of a random state as vanilla wires it ({@code RandomState}'s local {@code NoiseWiringHelper},
 * repeated here: it cannot be reached). Needed when a mod replaced the state's router with functions of its own that
 * cannot be rewritten (C2ME's density function compiler). This copy must follow vanilla by hand on every line.
 */
public final class NoiseWiring implements DensityFunction.Visitor {
    private static final Class<?> END_ISLANDS = DensityFunctions.endIslands(0L).getClass();
    private final RandomState state;
    private final long seed;
    private final boolean legacy;
    private final PositionalRandomFactory random;
    private final Map<DensityFunction, DensityFunction> wrapped = new HashMap<>();

    private NoiseWiring(RandomState state, NoiseGeneratorSettings settings, long seed) {
        this.state = state;
        this.seed = seed;
        this.legacy = settings.useLegacyRandomSource();
        // RandomState's own random, rebuilt from the same public calls.
        this.random = settings.getRandomSource().newInstance(seed).forkPositional();
    }

    /** {@code settings} and {@code seed} must be the ones the state was created with. */
    public static NoiseRouter wire(RandomState state, NoiseGeneratorSettings settings, long seed) {
        return settings.noiseRouter().mapAll(new NoiseWiring(state, settings, seed));
    }

    /** Whether the router can be rewritten with this mod's column caches; a compiler's own functions refuse or break. */
    public static boolean rewritable(NoiseRouter router) {
        try {
            router.mapAll(new ColumnCachingVisitor());
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private RandomSource newLegacyInstance(long offset) {
        return new LegacyRandomSource(seed + offset);
    }

    @Override
    public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder noiseHolder) {
        Holder<NormalNoise.NoiseParameters> holder = noiseHolder.noiseData();
        if (legacy) {
            if (holder.is(Noises.TEMPERATURE)) {
                return new DensityFunction.NoiseHolder(holder, NormalNoise.createLegacyNetherBiome(newLegacyInstance(0L),
                        new NormalNoise.NoiseParameters(-7, 1.0, 1.0)));
            }
            if (holder.is(Noises.VEGETATION)) {
                return new DensityFunction.NoiseHolder(holder, NormalNoise.createLegacyNetherBiome(newLegacyInstance(1L),
                        new NormalNoise.NoiseParameters(-7, 1.0, 1.0)));
            }
            if (holder.is(Noises.SHIFT)) {
                return new DensityFunction.NoiseHolder(holder, NormalNoise.create(random.fromHashOf(Noises.SHIFT.location()),
                        new NormalNoise.NoiseParameters(0, 0.0)));
            }
        }
        return new DensityFunction.NoiseHolder(holder, state.getOrCreateNoise(holder.unwrapKey().orElseThrow()));
    }

    private DensityFunction wrapNew(DensityFunction function) {
        if (function instanceof BlendedNoise blended) {
            return blended.withNewRandom(legacy ? newLegacyInstance(0L)
                    : random.fromHashOf(ResourceLocation.withDefaultNamespace("terrain")));
        }
        // The End's island function is not public: told apart by its class, made by vanilla's factory.
        return function.getClass() == END_ISLANDS ? DensityFunctions.endIslands(seed) : function;
    }

    @Override
    public DensityFunction apply(DensityFunction function) {
        return wrapped.computeIfAbsent(function, this::wrapNew);
    }
}
