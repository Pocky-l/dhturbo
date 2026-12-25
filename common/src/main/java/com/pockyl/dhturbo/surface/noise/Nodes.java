package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Arrays;

/** The nodes of a compiled density: one per vanilla function, computing exactly what that function computes. */
final class Nodes {
    private Nodes() {
    }

    /** Whether the node only scales and squeezes the input, so that it is above zero exactly when the input is. */
    static boolean keepsSign(Node node, Node input) {
        return node == input
                || node instanceof MultiplyConstant scaled && scaled.constant > 1e-6 && keepsSign(scaled.input, input)
                || node instanceof Mapped mapped && (mapped.shape == Shape.SQUEEZE || mapped.shape == Shape.HALF_NEGATIVE
                        || mapped.shape == Shape.QUARTER_NEGATIVE) && keepsSign(mapped.input, input);
    }

    static final class Constant extends Node {
        final double value;

        Constant(double value) {
            super(true, false, false);
            this.value = value;
        }

        @Override
        double compute(int x, int y, int z) {
            return value;
        }
    }

    /** {@code y_clamped_gradient}. */
    static final class Gradient extends Node {
        private final double fromY;
        private final double toY;
        private final double from;
        private final double to;

        Gradient(int fromY, int toY, double from, double to) {
            super(false, false, false);
            this.fromY = fromY;
            this.toY = toY;
            this.from = from;
            this.to = to;
        }

        @Override
        double compute(int x, int y, int z) {
            return Mth.clampedMap((double) y, fromY, toY, from, to);
        }
    }

    static final class Add extends Node {
        private final Node first;
        private final Node second;

        Add(Node first, Node second) {
            super(first.flat && second.flat, first.bounded || second.bounded, first.costly || second.costly);
            this.first = first;
            this.second = second;
        }

        @Override
        double compute(int x, int y, int z) {
            return first.at(x, y, z) + second.at(x, y, z);
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            first.bound(x, y, z, stage);
            double firstLow = first.low;
            double firstHigh = first.high;
            second.bound(x, y, z, stage);
            low = firstLow + second.low;
            high = firstHigh + second.high;
        }
    }

    static final class Multiply extends Node {
        private final Node first;
        private final Node second;

        Multiply(Node first, Node second) {
            super(first.flat && second.flat, first.bounded || second.bounded, first.costly || second.costly);
            this.first = first;
            this.second = second;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = first.at(x, y, z);
            return value == 0.0 ? 0.0 : value * second.at(x, y, z);
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            first.bound(x, y, z, stage);
            double firstLow = first.low;
            double firstHigh = first.high;
            if (firstLow == 0.0 && firstHigh == 0.0) {
                low = high = 0.0;
                return;
            }
            second.bound(x, y, z, stage);
            double a = firstLow * second.low;
            double b = firstLow * second.high;
            double c = firstHigh * second.low;
            double d = firstHigh * second.high;
            low = Math.min(Math.min(a, b), Math.min(c, d));
            high = Math.max(Math.max(a, b), Math.max(c, d));
        }
    }

    static final class AddConstant extends Node {
        private final Node input;
        private final double constant;

        AddConstant(Node input, double constant) {
            super(input.flat, input.bounded, input.costly);
            this.input = input;
            this.constant = constant;
        }

        @Override
        double compute(int x, int y, int z) {
            return input.at(x, y, z) + constant;
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            low = input.low + constant;
            high = input.high + constant;
        }
    }

    static final class MultiplyConstant extends Node {
        private final Node input;
        private final double constant;

        MultiplyConstant(Node input, double constant) {
            super(input.flat, input.bounded, input.costly);
            this.input = input;
            this.constant = constant;
        }

        @Override
        double compute(int x, int y, int z) {
            return input.at(x, y, z) * constant;
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            double a = input.low * constant;
            double b = input.high * constant;
            low = Math.min(a, b);
            high = Math.max(a, b);
        }
    }

    /** {@code min}; like vanilla the second input is left out when the first is below all it can be. */
    static final class Min extends Node {
        private final Node first;
        private final Node second;
        private final double secondMin;

        Min(Node first, Node second, double secondMin) {
            super(first.flat && second.flat, first.bounded || second.bounded, first.costly || second.costly);
            this.first = first;
            this.second = second;
            this.secondMin = secondMin;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = first.at(x, y, z);
            return value < secondMin ? value : Math.min(value, second.at(x, y, z));
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            first.bound(x, y, z, stage);
            double firstLow = first.low;
            double firstHigh = first.high;
            low = firstLow;
            high = firstHigh;
            if (firstHigh >= secondMin) {
                second.bound(x, y, z, stage);
                low = Math.min(firstLow, second.low);
                if (firstLow >= secondMin) {
                    high = Math.min(firstHigh, second.high);
                }
            }
        }
    }

    static final class Max extends Node {
        private final Node first;
        private final Node second;
        private final double secondMax;

        Max(Node first, Node second, double secondMax) {
            super(first.flat && second.flat, first.bounded || second.bounded, first.costly || second.costly);
            this.first = first;
            this.second = second;
            this.secondMax = secondMax;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = first.at(x, y, z);
            return value > secondMax ? value : Math.max(value, second.at(x, y, z));
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            first.bound(x, y, z, stage);
            double firstLow = first.low;
            double firstHigh = first.high;
            low = firstLow;
            high = firstHigh;
            if (firstLow <= secondMax) {
                second.bound(x, y, z, stage);
                high = Math.max(firstHigh, second.high);
                if (firstHigh <= secondMax) {
                    low = Math.max(firstLow, second.low);
                }
            }
        }
    }

    static final class Clamp extends Node {
        private final Node input;
        private final double min;
        private final double max;

        Clamp(Node input, double min, double max) {
            super(input.flat, input.bounded, input.costly);
            this.input = input;
            this.min = min;
            this.max = max;
        }

        @Override
        double compute(int x, int y, int z) {
            return Mth.clamp(input.at(x, y, z), min, max);
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            low = Mth.clamp(input.low, min, max);
            high = Mth.clamp(input.high, min, max);
        }
    }

    enum Shape {
        ABS, SQUARE, CUBE, HALF_NEGATIVE, QUARTER_NEGATIVE, INVERT, SQUEEZE
    }

    static final class Mapped extends Node {
        final Node input;
        final Shape shape;

        Mapped(Node input, Shape shape) {
            super(input.flat, input.bounded, input.costly);
            this.input = input;
            this.shape = shape;
        }

        private double map(double value) {
            return switch (shape) {
                case ABS -> Math.abs(value);
                case SQUARE -> value * value;
                case CUBE -> value * value * value;
                case HALF_NEGATIVE -> value > 0.0 ? value : value * 0.5;
                case QUARTER_NEGATIVE -> value > 0.0 ? value : value * 0.25;
                case INVERT -> 1.0 / value;
                case SQUEEZE -> {
                    double clamped = Mth.clamp(value, -1.0, 1.0);
                    yield clamped / 2.0 - clamped * clamped * clamped / 24.0;
                }
            };
        }

        @Override
        double compute(int x, int y, int z) {
            return map(input.at(x, y, z));
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            double a = map(input.low);
            double b = map(input.high);
            if (shape == Shape.SQUEEZE && a != b) {
                // A difference of two rounded numbers: the one shape whose rounding may bend the order.
                low = a - 1e-12;
                high = b + 1e-12;
            } else if (shape == Shape.ABS || shape == Shape.SQUARE) {
                low = input.low <= 0 && input.high >= 0 ? 0.0 : Math.min(a, b);
                high = Math.max(a, b);
            } else if (shape == Shape.INVERT) {
                // Falls on both sides of zero and jumps there: bounds around the jump say nothing.
                boolean jumps = input.low <= 0 && input.high >= 0;
                low = jumps ? at(x, y, z) : b;
                high = jumps ? low : a;
            } else {
                low = a;
                high = b;
            }
        }
    }

    static final class RangeChoice extends Node {
        private final Node input;
        private final double min;
        private final double max;
        private final Node inside;
        private final Node outside;

        RangeChoice(Node input, double min, double max, Node inside, Node outside) {
            super(input.flat && inside.flat && outside.flat, input.bounded || inside.bounded || outside.bounded,
                    input.costly || inside.costly || outside.costly);
            this.input = input;
            this.min = min;
            this.max = max;
            this.inside = inside;
            this.outside = outside;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = input.at(x, y, z);
            return value >= min && value < max ? inside.at(x, y, z) : outside.at(x, y, z);
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            double inputLow = input.low;
            double inputHigh = input.high;
            boolean canBeInside = inputHigh >= min && inputLow < max;
            boolean canBeOutside = inputLow < min || inputHigh >= max;
            double insideLow = Double.POSITIVE_INFINITY;
            double insideHigh = Double.NEGATIVE_INFINITY;
            if (canBeInside) {
                inside.bound(x, y, z, stage);
                insideLow = inside.low;
                insideHigh = inside.high;
            }
            if (canBeOutside) {
                outside.bound(x, y, z, stage);
                insideLow = Math.min(insideLow, outside.low);
                insideHigh = Math.max(insideHigh, outside.high);
            }
            low = insideLow;
            high = insideHigh;
        }
    }

    /** {@code interval_select}: one function per interval of the input (caves pick the scale of their noise by it). */
    static final class IntervalSelect extends Node {
        private final Node input;
        private final double[] thresholds;
        /** One more than thresholds: the last is for everything from the last threshold on. */
        private final Node[] choices;

        IntervalSelect(Node input, double[] thresholds, Node[] choices) {
            super(input.flat && Arrays.stream(choices).allMatch(choice -> choice.flat),
                    input.bounded || Arrays.stream(choices).anyMatch(choice -> choice.bounded),
                    input.costly || Arrays.stream(choices).anyMatch(choice -> choice.costly));
            this.input = input;
            this.thresholds = thresholds;
            this.choices = choices;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = input.at(x, y, z);
            for (int i = 0; i < thresholds.length; i++) {
                if (value < thresholds[i]) {
                    return choices[i].at(x, y, z);
                }
            }
            return choices[thresholds.length].at(x, y, z);
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            input.bound(x, y, z, stage);
            double inputLow = input.low;
            double inputHigh = input.high;
            double least = Double.POSITIVE_INFINITY;
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < choices.length; i++) {
                if ((i == thresholds.length || inputLow < thresholds[i]) && (i == 0 || inputHigh >= thresholds[i - 1])) {
                    choices[i].bound(x, y, z, stage);
                    least = Math.min(least, choices[i].low);
                    most = Math.max(most, choices[i].high);
                }
            }
            low = least;
            high = most;
        }
    }

    /** {@code noise}, {@code shift}: a noise at the scaled block position. */
    static final class Noise extends Node {
        private final FlatNoise noise;
        private final double scaleXZ;
        private final double scaleY;
        private final double factor;

        Noise(FlatNoise noise, double scaleXZ, double scaleY, double factor) {
            super(scaleY == 0.0, scaleY != 0.0, true);
            this.noise = noise;
            this.scaleXZ = scaleXZ;
            this.scaleY = scaleY;
            this.factor = factor;
        }

        @Override
        void computeBound(int x, int y, int z, int stage) {
            high = noise.limit * factor;
            low = -high;
        }

        @Override
        double compute(int x, int y, int z) {
            double value = flat ? noise.plane((double) x * scaleXZ, (double) z * scaleXZ)
                    : noise.value((double) x * scaleXZ, (double) y * scaleY, (double) z * scaleXZ);
            return value * factor;
        }
    }

    /** {@code shift_b}. */
    static final class ShiftB extends Node {
        private final FlatNoise noise;

        ShiftB(FlatNoise noise) {
            super(true, false, true);
            this.noise = noise;
        }

        @Override
        double compute(int x, int y, int z) {
            return noise.value((double) z * 0.25, (double) x * 0.25, 0.0) * 4.0;
        }
    }

    static final class ShiftedNoise extends Node {
        private final Node shiftX;
        private final Node shiftY;
        private final Node shiftZ;
        private final double scaleXZ;
        private final double scaleY;
        private final FlatNoise noise;
        /** The noise is only ever sampled at Y = 0. */
        private final boolean plane;

        ShiftedNoise(Node shiftX, Node shiftY, Node shiftZ, double scaleXZ, double scaleY, FlatNoise noise) {
            super(scaleY == 0.0 && shiftX.flat && shiftY.flat && shiftZ.flat, false, true);
            this.shiftX = shiftX;
            this.shiftY = shiftY;
            this.shiftZ = shiftZ;
            this.scaleXZ = scaleXZ;
            this.scaleY = scaleY;
            this.noise = noise;
            this.plane = scaleY == 0.0 && shiftY instanceof Constant constant && constant.value == 0.0;
        }

        @Override
        double compute(int x, int y, int z) {
            double noiseX = (double) x * scaleXZ + shiftX.at(x, y, z);
            double noiseZ = (double) z * scaleXZ + shiftZ.at(x, y, z);
            return plane ? noise.plane(noiseX, noiseZ)
                    : noise.value(noiseX, (double) y * scaleY + shiftY.at(x, y, z), noiseZ);
        }
    }

    static final class Islands extends Node {
        private final EndIslands islands;

        Islands(EndIslands islands) {
            super(true, false, true);
            this.islands = islands;
        }

        @Override
        double compute(int x, int y, int z) {
            return islands.value(x, z);
        }
    }

    /**
     * Values of a flat function per column, many columns at once: neighbouring requests (terrain, cell corners, biomes,
     * heights for structures) come back to the same ones. With {@code quarts} it is vanilla's {@code flat_cache}: the
     * function is sampled at Y = 0 on the corner of the 4x4 blocks the column belongs to, as in a noise chunk.
     */
    static final class ColumnTable extends Node {
        private static final int BITS = 10;

        private final Node input;
        private final boolean quarts;
        private final long[] keys = new long[1 << BITS];
        private final double[] values = new double[1 << BITS];
        private boolean zeroKnown;

        ColumnTable(Node input, boolean quarts) {
            super(true, false, true);
            this.input = input;
            this.quarts = quarts;
        }

        @Override
        double compute(int x, int y, int z) {
            int cornerX = quarts ? x & ~3 : x;
            int cornerZ = quarts ? z & ~3 : z;
            long key = (long) cornerX << 32 | cornerZ & 0xFFFFFFFFL;
            int index = (int) (key * 0x9E3779B97F4A7C15L + (key >>> 32) * 0xC2B2AE3D27D4EB4FL >>> 64 - BITS);
            // The column at 0, 0 has the key of an empty entry.
            if (keys[index] == key && (key != 0 || zeroKnown)) {
                return values[index];
            }
            double value = input.at(cornerX, 0, cornerZ);
            keys[index] = key;
            values[index] = value;
            if (key == 0) {
                zeroKnown = true;
            } else if (index == 0) {
                zeroKnown = false;
            }
            return value;
        }
    }

    /**
     * {@code cache_2d} around something that depends on Y after all (against its purpose): keeps the value of the first
     * height asked in a column, as vanilla does.
     */
    static final class FirstOfColumn extends Node {
        private final Node input;
        private int columnX = Integer.MIN_VALUE;
        private int columnZ = Integer.MIN_VALUE;
        private double value;

        FirstOfColumn(Node input) {
            super(true, false, true);
            this.input = input;
        }

        @Override
        double compute(int x, int y, int z) {
            if (x != columnX || z != columnZ) {
                value = input.at(x, y, z);
                columnX = x;
                columnZ = z;
            }
            return value;
        }
    }

    /** A function of a mod (or of a later vanilla), called as it is. */
    static final class Foreign extends Node {
        private final DensityFunction function;

        Foreign(DensityFunction function) {
            super(false, false, true);
            this.function = function;
        }

        @Override
        double compute(int x, int y, int z) {
            return function.compute(new DensityFunction.SinglePointContext(x, y, z));
        }
    }

    /** Stands for a value the caller sets before asking. */
    static final class Input extends Node {
        double value;

        Input() {
            super(false, false, false);
        }

        @Override
        double compute(int x, int y, int z) {
            return value;
        }
    }
}
