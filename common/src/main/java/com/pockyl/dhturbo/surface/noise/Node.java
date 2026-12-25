package com.pockyl.dhturbo.surface.noise;

/**
 * A density function compiled for sampling at single points ({@link DensityCompiler}). Nodes hold caches: a tree belongs
 * to one thread.
 * <p>
 * Besides its value a node can tell <em>bounds</em> of it, cheaper than the value itself. Searching a column for the
 * surface needs only the sign of most densities, and the terrain's own noise ({@link BlendedNode}, up to 40 octaves) is
 * most of their cost. The bounds are strict, so whatever is decided by them is what the exact value would have decided.
 */
public abstract class Node {
    /** Precisions of {@link #bound}, each closer and costlier; past the last one only the value itself is left. */
    static final int STAGES = 3;

    /** Far above the rounding of a crossing, in blocks. */
    private static final double CROSSING_ROUNDING = 1e-9;
    private static final int LAST_STAGE = STAGES - 1;
    /** Farther from zero than the density usually gets within a cell of the surface. */
    private static final double FAR = 0.6;

    /** The value does not depend on Y. */
    final boolean flat;
    /** Some of the value comes from a 3D noise: bounds are cheaper than the value. */
    final boolean bounded;
    /** Worth remembering when asked for again (a noise is below it). */
    final boolean costly;
    /** Several nodes use this one, or it is the part of a column that is the same at every height. */
    boolean remember;

    private boolean known;
    private int lastX;
    private int lastY;
    private int lastZ;
    private double last;

    private int boundStage = -1;
    private int boundX;
    private int boundY;
    private int boundZ;
    /** Results of {@link #bound}. */
    double low;
    double high;

    Node(boolean flat, boolean bounded, boolean costly) {
        this.flat = flat;
        this.bounded = bounded;
        this.costly = costly;
    }

    public final double at(int x, int y, int z) {
        if (!remember) {
            return compute(x, y, z);
        }
        if (known && x == lastX && z == lastZ && (flat || y == lastY)) {
            return last;
        }
        double value = compute(x, y, z);
        lastX = x;
        lastY = y;
        lastZ = z;
        last = value;
        known = true;
        return value;
    }

    abstract double compute(int x, int y, int z);

    /** Leaves in {@link #low} and {@link #high} what the value at the point surely lies between. */
    final void bound(int x, int y, int z, int stage) {
        if (!bounded) {
            low = high = at(x, y, z);
            return;
        }
        if (remember) {
            if (stage == boundStage && x == boundX && y == boundY && z == boundZ) {
                return;
            }
            boundStage = stage;
            boundX = x;
            boundY = y;
            boundZ = z;
        }
        computeBound(x, y, z, stage);
    }

    /** Only called on {@link #bounded} nodes; every operation rounds monotonically, so do the ends of the bounds. */
    void computeBound(int x, int y, int z, int stage) {
        low = high = at(x, y, z);
    }

    /** Whether the value at the point is above zero. */
    public final boolean positive(int x, int y, int z) {
        return positive(x, y, z, 0);
    }

    /** Skips the bounds before {@code stage}, when they are not expected to tell. */
    private boolean positive(int x, int y, int z, int stage) {
        if (bounded) {
            for (; stage < STAGES; stage++) {
                bound(x, y, z, stage);
                if (low > 0) {
                    return true;
                }
                if (high <= 0) {
                    return false;
                }
            }
        }
        double value = at(x, y, z);
        low = high = value;
        return value > 0;
    }

    /**
     * First open Y above the terrain in a column, by vanilla's cells: from the cell level {@code y} up to the first open
     * level or down to the first solid one, then linearly between the two. {@code maxY} when everything above is solid,
     * {@code minY} when everything below is open.
     */
    public final int surface(int x, int y, int z, int minY, int maxY, int cellHeight) {
        // Mostly the surface is in the first cell looked at, and both its ends are needed closely.
        if (positive(x, y, z, LAST_STAGE)) {
            while (true) {
                double solidLow = low;
                double solidHigh = high;
                int above = y + cellHeight;
                if (above >= maxY) {
                    return maxY;
                }
                if (!positive(x, above, z, solidLow > FAR ? 0 : LAST_STAGE)) {
                    return y + crossing(x, y, z, cellHeight, solidLow, solidHigh, low, high);
                }
                y = above;
            }
        }
        while (true) {
            double openLow = low;
            double openHigh = high;
            int below = y - cellHeight;
            if (below < minY) {
                return minY;
            }
            if (positive(x, below, z, openHigh < -FAR ? 0 : LAST_STAGE)) {
                return below + crossing(x, below, z, cellHeight, low, high, openLow, openHigh);
            }
            y = below;
        }
    }

    /**
     * Blocks from the solid level {@code y} to the zero of the density on the way to the open level above it, rounded up.
     * The zero moves up with either density: when both ends of their bounds give the same block, it is the one.
     */
    private int crossing(int x, int y, int z, int cellHeight, double solidLow, double solidHigh, double openLow,
                         double openHigh) {
        int first = blocks(solidLow, openLow, cellHeight, -CROSSING_ROUNDING);
        if (first == blocks(solidHigh, openHigh, cellHeight, CROSSING_ROUNDING)) {
            return first;
        }
        if (bounded) {
            // One of the two may have been told solid or open by a coarser bound.
            bound(x, y, z, LAST_STAGE);
            double solidLeast = low;
            double solidMost = high;
            bound(x, y + cellHeight, z, LAST_STAGE);
            if (solidLeast > 0 && high <= 0) {
                first = blocks(solidLeast, low, cellHeight, -CROSSING_ROUNDING);
                if (first == blocks(solidMost, high, cellHeight, CROSSING_ROUNDING)) {
                    return first;
                }
            }
        }
        return blocks(at(x, y, z), at(x, y + cellHeight, z), cellHeight, 0);
    }

    private static int blocks(double solid, double open, int cellHeight, double margin) {
        double blocks = solid / (solid - open) * cellHeight;
        return Math.min(cellHeight, (int) Math.ceil(blocks + margin));
    }

    /** Whether the other node has the same value at the point, and it lies within this one's bounds. */
    public final boolean agrees(Node other, int x, int y, int z) {
        double value = other.at(x, y, z);
        if (bounded) {
            for (int stage = 0; stage < STAGES; stage++) {
                bound(x, y, z, stage);
                if (value < low || value > high) {
                    return false;
                }
            }
        }
        double own = at(x, y, z);
        return own == value || Double.isNaN(own) && Double.isNaN(value);
    }
}
