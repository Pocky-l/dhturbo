package com.pockyl.dhturbo.surface;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

import java.util.Arrays;

/**
 * The End's island function with its values kept. It only looks at the 8x8 block area a column lies in, never at the
 * height, but costs 625 simplex noises per call, and the End's terrain asks for it on every cell level of every column:
 * nine tenths of an End tile went into computing the same few numbers again.
 * <p>
 * Not thread-safe, like the other column caches ({@link ColumnCachingVisitor}).
 */
final class EndIslands implements DensityFunction {
    private static final Class<?> VANILLA = DensityFunctions.endIslands(0L).getClass();
    /** Blocks the function lumps together. */
    private static final int AREA = 8;
    private static final int SIZE_BITS = 5;
    private static final int MASK = (1 << SIZE_BITS) - 1;

    private final DensityFunction wrapped;
    private final long[] keys = new long[1 << 2 * SIZE_BITS];
    private final double[] values = new double[1 << 2 * SIZE_BITS];

    EndIslands(DensityFunction wrapped) {
        this.wrapped = wrapped;
        Arrays.fill(keys, Long.MIN_VALUE);
    }

    /** Whether this is the game's own island function, which is not public. */
    static boolean is(DensityFunction function) {
        return function.getClass() == VANILLA;
    }

    @Override
    public double compute(FunctionContext context) {
        // Rounded towards zero, as the function itself does it.
        int x = context.blockX() / AREA;
        int z = context.blockZ() / AREA;
        long key = (long) x << 32 | z & 0xFFFFFFFFL;
        int slot = (x & MASK) << SIZE_BITS | z & MASK;
        if (keys[slot] != key) {
            values[slot] = wrapped.compute(context);
            keys[slot] = key;
        }
        return values[slot];
    }

    @Override
    public void fillArray(double[] array, ContextProvider contextProvider) {
        contextProvider.fillAllDirectly(array, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new EndIslands(wrapped));
    }

    @Override
    public double minValue() {
        return wrapped.minValue();
    }

    @Override
    public double maxValue() {
        return wrapped.maxValue();
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        throw new UnsupportedOperationException("Column caches are not serializable");
    }
}
