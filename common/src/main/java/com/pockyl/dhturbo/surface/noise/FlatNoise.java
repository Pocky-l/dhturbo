package com.pockyl.dhturbo.surface.noise;

import net.minecraft.world.level.levelgen.synth.NormalNoise;

/** Vanilla's {@link NormalNoise} (the sum of two octave noises) on flat tables, see {@link Octaves}. */
final class FlatNoise {
    /** {@code NormalNoise.INPUT_FACTOR}. */
    private static final double SECOND_SCALE = 1.0181268882175227;

    private final Octaves first;
    private final Octaves second;
    private final double factor;
    /** Nothing the noise gives is farther from zero. */
    final double limit;

    FlatNoise(NormalNoise noise) {
        this.first = Octaves.of(noise.first);
        this.second = Octaves.of(noise.second);
        this.factor = noise.valueFactor;
        // Vanilla's own limit, with room for the rounding of the octaves' sum.
        this.limit = noise.maxValue() * 1.000001;
    }

    double value(double x, double y, double z) {
        return (first.value(x, y, z) + second.value(x * SECOND_SCALE, y * SECOND_SCALE, z * SECOND_SCALE)) * factor;
    }

    /** {@code value(x, 0, z)}, a quarter cheaper. */
    double plane(double x, double z) {
        return (first.plane(x, z) + second.plane(x * SECOND_SCALE, z * SECOND_SCALE)) * factor;
    }
}
