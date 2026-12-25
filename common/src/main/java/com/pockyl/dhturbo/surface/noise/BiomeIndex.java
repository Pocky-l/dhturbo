package com.pockyl.dhturbo.surface.noise;

import net.minecraft.world.level.biome.Climate;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla's search tree over the climate points of a multi-noise biome source, flattened. Same tree, same order of
 * visits, same start from the last result: for a climate exactly on the edge between two biomes vanilla stays with the
 * one found last, and so does this.
 * <p>
 * The index is shared by all threads; a {@link Search} belongs to one.
 */
public final class BiomeIndex<T> {
    private static final int DIMENSIONS = 7;
    private static final int STRIDE = DIMENSIONS * 2;
    /** Nodes of an index small enough to look at all of them. */
    private static final int SMALL = 32;

    /** Per node the lowest and highest value of each dimension; the nodes of a parent follow each other. */
    private final short[] boxes;
    private final int[] firstChild;
    /** 0 for a leaf. */
    private final byte[] children;
    /** By node; null for a parent. */
    private final Object[] values;

    private BiomeIndex(short[] boxes, int[] firstChild, byte[] children, Object[] values) {
        this.boxes = boxes;
        this.firstChild = firstChild;
        this.children = children;
        this.values = values;
    }

    /** Null when the tree is not vanilla's or holds numbers vanilla's own data cannot. */
    @Nullable
    public static <T> BiomeIndex<T> of(Climate.ParameterList<T> list) {
        List<Climate.RTree.Node<T>> nodes = new ArrayList<>();
        nodes.add(list.index.root);
        List<Integer> firstChild = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            firstChild.add(nodes.size());
            if (nodes.get(i) instanceof Climate.RTree.SubTree<T> parent) {
                if (parent.children.length == 0 || parent.children.length > Byte.MAX_VALUE) {
                    return null;
                }
                nodes.addAll(List.of(parent.children));
            }
        }
        int size = nodes.size();
        short[] boxes = new short[size * STRIDE];
        byte[] children = new byte[size];
        Object[] values = new Object[size];
        for (int i = 0; i < size; i++) {
            Climate.RTree.Node<T> node = nodes.get(i);
            if (node.parameterSpace.length != DIMENSIONS) {
                return null;
            }
            for (int d = 0; d < DIMENSIONS; d++) {
                long min = node.parameterSpace[d].min();
                long max = node.parameterSpace[d].max();
                if (min < Short.MIN_VALUE || max > Short.MAX_VALUE || min > max) {
                    return null;
                }
                boxes[i * STRIDE + d * 2] = (short) min;
                boxes[i * STRIDE + d * 2 + 1] = (short) max;
            }
            if (node instanceof Climate.RTree.SubTree<T> parent) {
                children[i] = (byte) parent.children.length;
            } else if (node instanceof Climate.RTree.Leaf<T> leaf) {
                values[i] = leaf.value;
            } else {
                return null;
            }
        }
        return new BiomeIndex<>(boxes, firstChild.stream().mapToInt(Integer::intValue).toArray(), children, values);
    }

    /** {@code Climate.quantizeCoord} of a density. */
    public static long quantize(double value) {
        return (long) ((float) value * 10000.0F);
    }

    public Search<T> search() {
        return new Search<>(this);
    }

    /** One thread's searches: starting from the last result leaves little to visit, neighbours are alike. */
    public static final class Search<T> {
        private static final int RECENT_BITS = 10;

        private final BiomeIndex<T> index;
        private final long[] point = new long[DIMENSIONS];
        /** By climate, roughly: a node found there, plus one. */
        private final int[] recent = new int[1 << RECENT_BITS];
        /** Last result, -1 before the first. */
        private int last = -1;
        private int found;
        private long best;

        private Search(BiomeIndex<T> index) {
            this.index = index;
        }

        public T find(long temperature, long humidity, long continentalness, long erosion, long depth, long weirdness) {
            point[0] = temperature;
            point[1] = humidity;
            point[2] = continentalness;
            point[3] = erosion;
            point[4] = depth;
            point[5] = weirdness;
            found = last;
            best = last < 0 ? Long.MAX_VALUE : distance(last, Long.MAX_VALUE);
            // A result for a similar climate tells how close the closest surely is; which one it is, the search decides.
            int similar = bucket();
            int known = recent[similar] - 1;
            if (known >= 0 && known != last) {
                best = Math.min(best, distance(known, best) + 1);
            }
            // Nothing is closer than 0.
            if (best > 0) {
                visitAll();
            }
            last = found;
            recent[similar] = found + 1;
            return value(found);
        }

        /** The last result, for {@link #startFrom}. */
        public int last() {
            return last;
        }

        /** Makes a result found earlier the start of the next search, as if it had been searched again. */
        public void startFrom(int leaf) {
            last = leaf;
        }

        /**
         * Whether another biome may be as close to the last point as the result, so that a search with another start may
         * find that one. Checked where it happens: in a big index of adjoining biomes on the outermost values of the
         * result, in a small one (the Nether's few single points) anywhere.
         */
        public boolean ambiguous() {
            if (index.values.length <= SMALL) {
                for (int node = 0; node < index.values.length; node++) {
                    if (node != last && index.children[node] == 0 && distance(node, Long.MAX_VALUE) == best) {
                        return true;
                    }
                }
                return false;
            }
            short[] boxes = index.boxes;
            for (int d = 0, i = last * STRIDE; d < DIMENSIONS - 1; d++, i += 2) {
                if (boxes[i] != boxes[i + 1] && (point[d] == boxes[i] || point[d] == boxes[i + 1])) {
                    return true;
                }
            }
            return false;
        }

        private int bucket() {
            long hash = 0;
            for (int d = 0; d < DIMENSIONS - 1; d++) {
                hash = hash * 31 + (point[d] >> 10);
            }
            return (int) (hash * 0x9E3779B97F4A7C15L >>> 64 - RECENT_BITS);
        }

        private void visitAll() {
            if (index.children[0] == 0) {
                found = 0;
            } else {
                visit(0);
            }
        }

        /** Whether {@code value} is as close to the point last searched as the result. */
        public boolean tied(T value) {
            long closest = distance(last, Long.MAX_VALUE);
            for (int node = 0; node < index.values.length; node++) {
                if (index.values[node] == value && distance(node, Long.MAX_VALUE) == closest) {
                    return true;
                }
            }
            return false;
        }

        @SuppressWarnings("unchecked")
        private T value(int leaf) {
            return (T) index.values[leaf];
        }

        /** In vanilla's order, which decides between equally distant biomes. */
        private void visit(int node) {
            int first = index.firstChild[node];
            int end = first + index.children[node];
            for (int child = first; child < end; child++) {
                long distance = distance(child, best);
                if (best > distance) {
                    if (index.children[child] == 0) {
                        best = distance;
                        found = child;
                    } else {
                        visit(child);
                    }
                }
            }
        }

        /** Squared distance of the point to a node's box; stops adding up once {@code limit} is reached. */
        private long distance(int node, long limit) {
            short[] boxes = index.boxes;
            long[] at = point;
            long sum = 0L;
            for (int i = node * STRIDE, d = 0; d < DIMENSIONS; d++, i += 2) {
                long value = at[d];
                long outside = Math.max(0L, Math.max(value - boxes[i + 1], boxes[i] - value));
                sum += outside * outside;
                if (sum >= limit) {
                    return sum;
                }
            }
            return sum;
        }
    }
}
