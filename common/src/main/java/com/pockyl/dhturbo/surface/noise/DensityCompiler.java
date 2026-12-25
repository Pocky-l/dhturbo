package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Turns wired density functions into {@link Node} trees that compute the same values without garbage and with far less
 * work: equal parts of a function are computed once per point, parts that do not depend on the height once per column,
 * and noises run on flat tables ({@link Octaves}).
 * <p>
 * Vanilla only honours the cache markers ({@code flat_cache}, {@code cache_2d}, ...) inside a {@code NoiseChunk}; here the 2D
 * ones become caches keyed by the column, the others are dropped. Functions the compiler does not know (mods) are
 * called as they are, with their known inputs compiled.
 * <p>
 * The compiler holds what is immutable (noise tables) and is shared by all threads; every thread opens its own
 * {@link #session}.
 */
public final class DensityCompiler {
    private static final KeyDispatchDataCodec<? extends DensityFunction> FLAT_CACHE =
            DensityFunctions.flatCache(DensityFunctions.zero()).codec();
    private static final KeyDispatchDataCodec<? extends DensityFunction> CACHE_2D =
            DensityFunctions.cache2d(DensityFunctions.zero()).codec();
    private static final KeyDispatchDataCodec<? extends DensityFunction> INTERPOLATED =
            DensityFunctions.interpolated(DensityFunctions.zero()).codec();

    /** Vanilla noise object to its tables. */
    private final Map<Object, Object> tables = new IdentityHashMap<>();

    public Session session() {
        return new Session(null);
    }

    /** Compiles {@code function} with a value set by the caller in place of what vanilla interpolates between cell corners. */
    public Around around(DensityFunction function) {
        Nodes.Input input = new Nodes.Input();
        return new Around(new Session(input).compile(function), input);
    }

    /** Like {@link #around}, with {@code rewriter} preparing the function instead of the compiler. */
    public Around aroundUncompiled(DensityFunction function, UnaryOperator<DensityFunction> rewriter) {
        Nodes.Input input = new Nodes.Input();
        DensityFunction inputFunction = new CompiledDensity(input, -1e6, 1e6);
        DensityFunction replaced = function.mapAll(part -> part instanceof DensityFunctions.MarkerOrMarked marker
                && marker.codec() == INTERPOLATED ? inputFunction : part);
        return new Around(new Nodes.Foreign(rewriter.apply(replaced)), input);
    }

    /** A final density as a function of its interpolated value. Belongs to one thread. */
    public static final class Around {
        private final Node node;
        private final Nodes.Input input;

        private Around(Node node, Nodes.Input input) {
            this.node = node;
            this.input = input;
        }

        public double at(double interpolated, int x, int y, int z) {
            input.value = interpolated;
            return node.at(x, y, z);
        }

        /** Whether the result is above zero exactly when the interpolated value is (down to 1e-100). */
        public boolean keepsSign() {
            return Nodes.keepsSign(node, input);
        }
    }

    @Nullable
    private synchronized FlatNoise noise(NormalNoise noise) {
        if (noise.getClass() != NormalNoise.class || noise.first.getClass() != PerlinNoise.class
                || noise.second.getClass() != PerlinNoise.class) {
            return null;
        }
        return (FlatNoise) tables.computeIfAbsent(noise, key -> new FlatNoise(noise));
    }

    @Nullable
    private synchronized BlendedNode.Tables blended(BlendedNoise noise) {
        return noise.getClass() != BlendedNoise.class ? null
                : (BlendedNode.Tables) tables.computeIfAbsent(noise, key -> BlendedNode.Tables.of(noise));
    }

    private synchronized EndIslands islands(DensityFunctions.EndIslandDensityFunction islands) {
        return (EndIslands) tables.computeIfAbsent(islands, key -> new EndIslands(islands.islandNoise));
    }

    /** Compiles functions for one thread; the functions of a session share their caches. */
    public final class Session {
        @Nullable
        private final Nodes.Input interpolated;
        private final Map<DensityFunction, Node> compiled = new IdentityHashMap<>();
        /** Nodes by what they compute: equal parts of the functions become one node. */
        private final Map<List<Object>, Node> nodes = new HashMap<>();

        private Session(@Nullable Nodes.Input interpolated) {
            this.interpolated = interpolated;
        }

        public Node compile(DensityFunction function) {
            Node node = known(function);
            return node != null ? node : foreign(function);
        }

        /** Like {@link #compile}, with the values of many columns kept; for functions that do not depend on Y. */
        public Node compileForColumns(DensityFunction function) {
            Node node = compile(function);
            return node.flat && node.costly && !(node instanceof Nodes.ColumnTable) ? table(node, false) : node;
        }

        /** The function itself behind the interface of a node: nothing compiled, nothing shared. */
        public Node uncompiled(DensityFunction function) {
            return new Nodes.Foreign(function);
        }

        /** The node as a density function, for code that wants one. */
        public DensityFunction asFunction(Node node, DensityFunction original) {
            return new CompiledDensity(node, original.minValue(), original.maxValue());
        }

        private Node foreign(DensityFunction function) {
            Node node = compiled.get(function);
            if (node != null) {
                node.remember = true;
                return node;
            }
            DensityFunction rewritten = function.mapAll(part -> {
                Node known = known(part);
                return known == null ? part : asFunction(known, part);
            });
            node = new Nodes.Foreign(rewritten);
            compiled.put(function, node);
            return node;
        }

        /** Null when the function is none of vanilla's. */
        @Nullable
        private Node known(DensityFunction function) {
            if (function instanceof CompiledDensity done) {
                return done.node;
            }
            if (function instanceof DensityFunctions.HolderHolder holder) {
                return compile(holder.function().value());
            }
            Node node = compiled.get(function);
            if (node instanceof Nodes.Foreign) {
                return null;
            }
            if (node != null) {
                node.remember = node.costly;
                return node;
            }
            node = translate(function);
            if (node != null) {
                compiled.put(function, node);
            }
            return node;
        }

        @Nullable
        private Node translate(DensityFunction function) {
            if (function instanceof DensityFunctions.MarkerOrMarked marker) {
                return marker(marker);
            }
            if (function instanceof DensityFunctions.Ap2 pair) {
                Node first = compile(pair.argument1());
                Node second = compile(pair.argument2());
                return switch (pair.type()) {
                    case ADD -> intern(new Nodes.Add(first, second), List.of("add", first, second), first, second);
                    case MUL -> intern(new Nodes.Multiply(first, second), List.of("mul", first, second), first, second);
                    case MIN -> {
                        double limit = pair.argument2().minValue();
                        yield intern(new Nodes.Min(first, second, limit), List.of("min", first, second, limit), first, second);
                    }
                    case MAX -> {
                        double limit = pair.argument2().maxValue();
                        yield intern(new Nodes.Max(first, second, limit), List.of("max", first, second, limit), first, second);
                    }
                };
            }
            if (function instanceof DensityFunctions.MulOrAdd pair) {
                Node input = compile(pair.input());
                double constant = pair.argument();
                return pair.specificType() == DensityFunctions.MulOrAdd.Type.MUL
                        ? intern(new Nodes.MultiplyConstant(input, constant), List.of("mul", input, constant), input)
                        : intern(new Nodes.AddConstant(input, constant), List.of("add", input, constant), input);
            }
            if (function instanceof DensityFunctions.Constant constant) {
                return constant(constant.value());
            }
            if (function == SolidDensity.INSTANCE) {
                return constant(SolidDensity.VALUE);
            }
            if (function == DensityFunctions.blendAlpha()) {
                return constant(1.0);
            }
            if (function == DensityFunctions.blendOffset() || function == DensityFunctions.BeardifierMarker.INSTANCE) {
                return constant(0.0);
            }
            if (function instanceof DensityFunctions.BlendDensity blend) {
                // Without old chunks to blend with, the blender returns the density it is given.
                return compile(blend.input());
            }
            if (function instanceof DensityFunctions.Clamp clamp) {
                Node input = compile(clamp.input());
                return intern(new Nodes.Clamp(input, clamp.minValue(), clamp.maxValue()),
                        List.of("clamp", input, clamp.minValue(), clamp.maxValue()), input);
            }
            if (function instanceof DensityFunctions.Mapped mapped) {
                Node input = compile(mapped.input());
                Nodes.Shape shape = switch (mapped.type()) {
                    case ABS -> Nodes.Shape.ABS;
                    case SQUARE -> Nodes.Shape.SQUARE;
                    case CUBE -> Nodes.Shape.CUBE;
                    case HALF_NEGATIVE -> Nodes.Shape.HALF_NEGATIVE;
                    case QUARTER_NEGATIVE -> Nodes.Shape.QUARTER_NEGATIVE;
                    case INVERT -> Nodes.Shape.INVERT;
                    case SQUEEZE -> Nodes.Shape.SQUEEZE;
                };
                return intern(new Nodes.Mapped(input, shape), List.of(shape, input), input);
            }
            if (function instanceof DensityFunctions.RangeChoice choice) {
                Node input = compile(choice.input());
                Node inside = compile(choice.whenInRange());
                Node outside = compile(choice.whenOutOfRange());
                return intern(new Nodes.RangeChoice(input, choice.minInclusive(), choice.maxExclusive(), inside, outside),
                        List.of("range", input, choice.minInclusive(), choice.maxExclusive(), inside, outside),
                        input, inside, outside);
            }
            if (function instanceof DensityFunctions.YClampedGradient gradient) {
                return intern(new Nodes.Gradient(gradient.fromY(), gradient.toY(), gradient.fromValue(), gradient.toValue()),
                        List.of("gradient", gradient.fromY(), gradient.toY(), gradient.fromValue(), gradient.toValue()));
            }
            if (function instanceof DensityFunctions.Spline spline) {
                SplineNode node = SplineNode.of(spline.spline(), coordinate -> compile(coordinate.function().value()));
                return node == null ? null : intern(node, List.of("spline", new Same(spline)));
            }
            return noise(function);
        }

        @Nullable
        private Node noise(DensityFunction function) {
            if (function instanceof BlendedNoise blended) {
                BlendedNode.Tables made = blended(blended);
                return made == null ? null : intern(new BlendedNode(made), List.of("blended", new Same(made)));
            }
            if (function instanceof DensityFunctions.EndIslandDensityFunction islands) {
                EndIslands made = islands(islands);
                return intern(new Nodes.Islands(made), List.of("islands", new Same(made)));
            }
            if (function instanceof DensityFunctions.Noise noise) {
                return noise(noise.noise(), noise.xzScale(), noise.yScale(), 1.0);
            }
            if (function instanceof DensityFunctions.Shift shift) {
                return noise(shift.offsetNoise(), 0.25, 0.25, 4.0);
            }
            if (function instanceof DensityFunctions.ShiftA shift) {
                return noise(shift.offsetNoise(), 0.25, 0.0, 4.0);
            }
            if (function instanceof DensityFunctions.ShiftB shift) {
                if (shift.offsetNoise().noise() == null) {
                    return constant(0.0);
                }
                FlatNoise tables = DensityCompiler.this.noise(shift.offsetNoise().noise());
                return tables == null ? null : intern(new Nodes.ShiftB(tables), List.of("shift_b", tables));
            }
            if (function instanceof DensityFunctions.ShiftedNoise shifted) {
                if (shifted.noise().noise() == null) {
                    return constant(0.0);
                }
                FlatNoise tables = DensityCompiler.this.noise(shifted.noise().noise());
                if (tables == null) {
                    return null;
                }
                Node x = compile(shifted.shiftX());
                Node y = compile(shifted.shiftY());
                Node z = compile(shifted.shiftZ());
                return intern(new Nodes.ShiftedNoise(x, y, z, shifted.xzScale(), shifted.yScale(), tables),
                        List.of("shifted", x, y, z, shifted.xzScale(), shifted.yScale(), tables), x, y, z);
            }
            if (function instanceof DensityFunctions.WeirdScaledSampler weird) {
                if (weird.noise().noise() == null) {
                    return constant(0.0);
                }
                FlatNoise tables = DensityCompiler.this.noise(weird.noise().noise());
                String rarity = weird.rarityValueMapper().getSerializedName();
                if (tables == null || !rarity.equals("type_1") && !rarity.equals("type_2")) {
                    return null;
                }
                Node input = compile(weird.input());
                return intern(new Nodes.Weird(input, tables, rarity.equals("type_1")),
                        List.of("weird", input, tables, rarity), input);
            }
            return null;
        }

        @Nullable
        private Node noise(DensityFunction.NoiseHolder holder, double scaleXZ, double scaleY, double factor) {
            if (holder.noise() == null) {
                return constant(0.0);
            }
            FlatNoise tables = DensityCompiler.this.noise(holder.noise());
            return tables == null ? null : intern(new Nodes.Noise(tables, scaleXZ, scaleY, factor),
                    List.of("noise", tables, scaleXZ, scaleY, factor));
        }

        private Node marker(DensityFunctions.MarkerOrMarked marker) {
            KeyDispatchDataCodec<? extends DensityFunction> codec = marker.codec();
            if (codec == INTERPOLATED && interpolated != null) {
                return interpolated;
            }
            Node wrapped = compile(marker.wrapped());
            if (codec == FLAT_CACHE) {
                return wrapped instanceof Nodes.Constant ? wrapped : table(wrapped, true);
            }
            if (codec == CACHE_2D) {
                if (!wrapped.flat) {
                    return intern(new Nodes.FirstOfColumn(wrapped), List.of("first", wrapped));
                }
                wrapped.remember = wrapped.costly;
            }
            return wrapped;
        }

        private Node table(Node input, boolean quarts) {
            return intern(new Nodes.ColumnTable(input, quarts), List.of("table", input, quarts));
        }

        private Node constant(double value) {
            return intern(new Nodes.Constant(value), List.of("constant", value));
        }

        /**
         * The node, or the one already made for the same computation, which then remembers its value for both users.
         * So do the parts of a column that stay the same at every height.
         */
        private Node intern(Node node, List<Object> key, Node... inputs) {
            // Costly without a costly input: a noise, which depends on the position too (the Nether's are shifted by zero).
            if (inputs.length > 0 && !node.costly
                    && Arrays.stream(inputs).allMatch(input -> input instanceof Nodes.Constant)) {
                return constant(node.compute(0, 0, 0));
            }
            Node same = nodes.putIfAbsent(key, node);
            if (same != null) {
                same.remember = same.costly;
                return same;
            }
            if (!node.flat) {
                for (Node input : inputs) {
                    if (input.flat && input.costly) {
                        input.remember = true;
                    }
                }
            }
            return node;
        }
    }

    /** Equal only for the same object, whatever its class thinks of equality. */
    private static final class Same {
        private final Object object;

        Same(Object object) {
            this.object = object;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Same same && same.object == object;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(object);
        }
    }
}
