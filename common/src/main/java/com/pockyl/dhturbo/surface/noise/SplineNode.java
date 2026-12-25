package com.pockyl.dhturbo.surface.noise;

import net.minecraft.util.CubicSpline;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunctions;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Vanilla's nested terrain splines. The same few coordinates (continents, erosion, ridges) steer every level of the
 * nesting: they are computed once, then the splines are plain float arithmetic.
 */
final class SplineNode extends Node {
    private final Node[] coordinates;
    private final float[] position;
    private final Curve root;

    private SplineNode(Node[] coordinates, boolean flat, Curve root) {
        super(flat, false, true);
        this.coordinates = coordinates;
        this.position = new float[coordinates.length];
        this.root = root;
    }

    /** Null for a spline that is not made of vanilla's parts. */
    @Nullable
    static SplineNode of(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline,
                         Function<DensityFunctions.Spline.Coordinate, Node> compiler) {
        List<Node> coordinates = new ArrayList<>();
        Curve root = curve(spline, compiler, coordinates);
        return root == null ? null
                : new SplineNode(coordinates.toArray(new Node[0]), coordinates.stream().allMatch(node -> node.flat), root);
    }

    @Nullable
    private static Curve curve(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline,
                               Function<DensityFunctions.Spline.Coordinate, Node> compiler, List<Node> coordinates) {
        if (spline instanceof CubicSpline.Constant<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> constant) {
            return new Curve(constant.value());
        }
        if (!(spline instanceof CubicSpline.Multipoint<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> points)) {
            return null;
        }
        Node coordinate = compiler.apply(points.coordinate());
        int index = coordinates.indexOf(coordinate);
        if (index < 0) {
            index = coordinates.size();
            coordinates.add(coordinate);
        }
        Curve[] values = new Curve[points.values().size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = curve(points.values().get(i), compiler, coordinates);
            if (values[i] == null) {
                return null;
            }
        }
        return new Curve(index, points.locations(), values, points.derivatives());
    }

    @Override
    double compute(int x, int y, int z) {
        for (int i = 0; i < coordinates.length; i++) {
            position[i] = (float) coordinates[i].at(x, y, z);
        }
        return root.at(position);
    }

    /** One spline of the nesting, or a constant. */
    private static final class Curve {
        private final float constant;
        private final int coordinate;
        private final float @Nullable [] locations;
        private final Curve[] values;
        private final float[] derivatives;

        Curve(float constant) {
            this.constant = constant;
            this.coordinate = 0;
            this.locations = null;
            this.values = new Curve[0];
            this.derivatives = new float[0];
        }

        Curve(int coordinate, float[] locations, Curve[] values, float[] derivatives) {
            this.constant = 0;
            this.coordinate = coordinate;
            this.locations = locations;
            this.values = values;
            this.derivatives = derivatives;
        }

        /** {@code CubicSpline.Multipoint.apply}. */
        float at(float[] position) {
            if (locations == null) {
                return constant;
            }
            float here = position[coordinate];
            int start = intervalStart(here);
            int end = locations.length - 1;
            if (start < 0) {
                return extend(here, 0, position);
            }
            if (start == end) {
                return extend(here, end, position);
            }
            float from = locations[start];
            float to = locations[start + 1];
            float t = (here - from) / (to - from);
            float first = values[start].at(position);
            float second = values[start + 1].at(position);
            float bendFirst = derivatives[start] * (to - from) - (second - first);
            float bendSecond = -derivatives[start + 1] * (to - from) + (second - first);
            return Mth.lerp(t, first, second) + t * (1.0F - t) * Mth.lerp(t, bendFirst, bendSecond);
        }

        private float extend(float here, int index, float[] position) {
            float value = values[index].at(position);
            float derivative = derivatives[index];
            return derivative == 0.0F ? value : value + derivative * (here - locations[index]);
        }

        /** {@code Mth.binarySearch} for the first location above {@code here}, minus one. */
        private int intervalStart(float here) {
            int min = 0;
            int left = locations.length;
            while (left > 0) {
                int half = left / 2;
                int middle = min + half;
                if (here < locations[middle]) {
                    left = half;
                } else {
                    min = middle + 1;
                    left -= half + 1;
                }
            }
            return min - 1;
        }
    }
}
