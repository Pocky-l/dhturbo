package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Always solid: takes the place of a cave. Declares an unbounded range: with a constant's exact range vanilla logs a
 * huge warning for every {@code min}/{@code max} whose inputs cannot overlap, which is the whole point here.
 */
public final class SolidDensity implements DensityFunction.SimpleFunction {
    public static final DensityFunction INSTANCE = new SolidDensity();
    static final double VALUE = 64.0;

    private SolidDensity() {
    }

    @Override
    public double compute(FunctionContext context) {
        return VALUE;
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
