package com.pockyl.dhturbo.surface;

import net.minecraft.util.Mth;

import java.util.Arrays;

/**
 * Single blocks of the terrain with caves ({@link SurfaceSampler#blockDensity}) for searches that walk along columns: the
 * four corner columns of a cell keep the values found, and neighbouring columns share them. No garbage, not
 * thread-safe.
 */
final class CornerColumns {
    /** Corner columns kept, per axis; the four corners of a cell never take each other's place. */
    private static final int WINDOW_BITS = 4;
    private static final int WINDOW = 1 << WINDOW_BITS;

    private final SurfaceSampler sampler;
    private final int minY;
    private final int cellWidth;
    private final int cellHeight;
    private final double[][] columns = new double[WINDOW * WINDOW][];
    private final long[] keys = new long[WINDOW * WINDOW];

    private int x;
    private int z;
    private int cellX;
    private int cellZ;
    private double inX;
    private double inZ;
    /** Of the corners west-north, east-north, west-south, east-south. */
    private final double[][] corners = new double[4][];

    CornerColumns(SurfaceSampler sampler) {
        this.sampler = sampler;
        this.minY = sampler.minY();
        this.cellWidth = sampler.cellWidth();
        this.cellHeight = sampler.cellHeight();
    }

    /** Moves to a column. */
    CornerColumns at(int x, int z) {
        this.x = x;
        this.z = z;
        this.cellX = Math.floorDiv(x, cellWidth);
        this.cellZ = Math.floorDiv(z, cellWidth);
        this.inX = (double) (x - cellX * cellWidth) / cellWidth;
        this.inZ = (double) (z - cellZ * cellWidth) / cellWidth;
        for (int i = 0; i < corners.length; i++) {
            corners[i] = column(cellX + (i & 1), cellZ + (i >> 1));
        }
        return this;
    }

    private double[] column(int columnX, int columnZ) {
        int index = columnX & WINDOW - 1 | (columnZ & WINDOW - 1) << WINDOW_BITS;
        long key = (long) columnX << 32 | columnZ & 0xFFFFFFFFL;
        double[] column = columns[index];
        if (column == null) {
            column = columns[index] = new double[(sampler.maxY() - minY) / cellHeight + 2];
        } else if (keys[index] == key) {
            return column;
        }
        keys[index] = key;
        Arrays.fill(column, Double.NaN);
        return column;
    }

    private double corner(int corner, int level) {
        double value = corners[corner][level];
        if (Double.isNaN(value)) {
            value = sampler.realDensity((cellX + (corner & 1)) * cellWidth, minY + level * cellHeight,
                    (cellZ + (corner >> 1)) * cellWidth);
            corners[corner][level] = value;
        }
        return value;
    }

    /** Whether the block of the current column is solid; {@code y} within the world. */
    boolean solid(int y) {
        if (!sampler.interpolates()) {
            // The final density is probed directly; caves are not part of it.
            return sampler.density(x, y, z) > 0;
        }
        int level = (y - minY) / cellHeight;
        double inY = (double) (y - minY - level * cellHeight) / cellHeight;
        return sampler.solid(Mth.lerp3(inX, inY, inZ, corner(0, level), corner(1, level), corner(0, level + 1),
                corner(1, level + 1), corner(2, level), corner(3, level), corner(2, level + 1), corner(3, level + 1)),
                x, y, z);
    }
}
