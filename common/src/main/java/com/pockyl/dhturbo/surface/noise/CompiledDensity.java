package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/** A compiled node where vanilla or a mod expects a density function. Belongs to one thread, like the node. */
final class CompiledDensity implements DensityFunction {
    final Node node;
    private final double minValue;
    private final double maxValue;

    CompiledDensity(Node node, double minValue, double maxValue) {
        this.node = node;
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    @Override
    public double compute(FunctionContext context) {
        return node.at(context.blockX(), context.blockY(), context.blockZ());
    }

    @Override
    public void fillArray(double[] array, ContextProvider contextProvider) {
        contextProvider.fillAllDirectly(array, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(this);
    }

    @Override
    public double minValue() {
        return minValue;
    }

    @Override
    public double maxValue() {
        return maxValue;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        throw new UnsupportedOperationException("Compiled densities are not serializable");
    }
}
