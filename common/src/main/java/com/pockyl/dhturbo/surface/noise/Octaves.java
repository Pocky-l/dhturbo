package com.pockyl.dhturbo.surface.noise;

import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/**
 * Vanilla's {@link PerlinNoise} on flat tables. Vanilla walks through an object, a private permutation lookup and an
 * {@code int[]} gradient per corner. Neighbouring grid points are always looked up together, so the tables here hold
 * them in pairs: 7 lookups instead of 22. The arithmetic and its order are vanilla's, so the results are equal bit for
 * bit (the sign of a zero aside).
 * <p>
 * Immutable, shared by all threads.
 */
final class Octaves {
    /** Vanilla's gradients ({@code SimplexNoise.GRADIENT}), four entries each. */
    private static final double[] GRADIENTS = {
            1, 1, 0, 0, -1, 1, 0, 0, 1, -1, 0, 0, -1, -1, 0, 0,
            1, 0, 1, 0, -1, 0, 1, 0, 1, 0, -1, 0, -1, 0, -1, 0,
            0, 1, 1, 0, 0, -1, 1, 0, 0, 1, -1, 0, 0, -1, -1, 0,
            1, 1, 0, 0, 0, -1, 1, 0, -1, 1, 0, 0, 0, -1, -1, 0};
    private static final double WRAP = 3.3554432E7;
    /** Closer to zero than half of {@link #WRAP}: wrapping changes nothing. */
    private static final double UNWRAPPED = 1.6E7;

    /** Octaves that exist (vanilla leaves out the ones without amplitude). */
    final int size;
    /** By octave, 256 entries: the permutation of a grid coordinate (low byte) and of the next one (high byte). */
    private final char[][] pairs;
    /** By octave, 256 entries: the gradients (0 to 15) of a grid coordinate (low half) and of the next one. */
    private final byte[][] gradients;
    private final double[] offsetX;
    private final double[] offsetY;
    private final double[] offsetZ;
    private final double[] amplitude;
    private final double[] frequency;
    private final double[] weight;
    /**
     * For the plane y = 0, where most noises are sampled (climate, shifts): the permutation of an X grid coordinate
     * already looked up again for the grid level below and the one above, the height within the grid cell and its fade.
     */
    private final char[][] planePairs;
    private final double[] planeY;
    private final double[] planeFade;

    private Octaves(ImprovedNoise[] levels, double[] amplitude, double[] frequency, double[] weight) {
        this.size = levels.length;
        this.amplitude = amplitude;
        this.frequency = frequency;
        this.weight = weight;
        this.pairs = new char[size][256];
        this.gradients = new byte[size][256];
        this.offsetX = new double[size];
        this.offsetY = new double[size];
        this.offsetZ = new double[size];
        this.planePairs = new char[size][256];
        this.planeY = new double[size];
        this.planeFade = new double[size];
        for (int o = 0; o < size; o++) {
            ImprovedNoise level = levels[o];
            offsetX[o] = level.xo;
            offsetY[o] = level.yo;
            offsetZ[o] = level.zo;
            int gridY = floor(level.yo);
            planeY[o] = level.yo - gridY;
            planeFade[o] = fade(planeY[o]);
            for (int i = 0; i < 256; i++) {
                int hash = level.p[i] & 0xFF;
                int next = level.p[i + 1 & 0xFF] & 0xFF;
                pairs[o][i] = (char) (hash | next << 8);
                gradients[o][i] = (byte) (hash & 15 | (next & 15) << 4);
                planePairs[o][i] = (char) (level.p[hash + gridY & 0xFF] & 0xFF
                        | (level.p[hash + gridY + 1 & 0xFF] & 0xFF) << 8);
            }
        }
    }

    static Octaves of(PerlinNoise noise) {
        int count = 0;
        for (ImprovedNoise level : noise.noiseLevels) {
            if (level != null) {
                count++;
            }
        }
        ImprovedNoise[] levels = new ImprovedNoise[count];
        double[] amplitude = new double[count];
        double[] frequency = new double[count];
        double[] weight = new double[count];
        double inputFactor = noise.lowestFreqInputFactor;
        double valueFactor = noise.lowestFreqValueFactor;
        int o = 0;
        for (int i = 0; i < noise.noiseLevels.length; i++) {
            if (noise.noiseLevels[i] != null) {
                levels[o] = noise.noiseLevels[i];
                amplitude[o] = noise.amplitudes.getDouble(i);
                frequency[o] = inputFactor;
                weight[o++] = valueFactor;
            }
            inputFactor *= 2.0;
            valueFactor /= 2.0;
        }
        return new Octaves(levels, amplitude, frequency, weight);
    }

    /** The given octaves only, all of them present: vanilla's blended noise weighs them itself. */
    static Octaves of(ImprovedNoise[] levels) {
        return new Octaves(levels, new double[levels.length], new double[levels.length], new double[levels.length]);
    }

    static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }

    static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    static double wrap(double value) {
        if (value > -UNWRAPPED && value < UNWRAPPED) {
            return value;
        }
        double turns = value / WRAP + 0.5;
        long whole = (long) turns;
        return value - (double) (turns < whole ? whole - 1L : whole) * WRAP;
    }

    /** {@code PerlinNoise.getValue(x, y, z)}. */
    double value(double x, double y, double z) {
        double sum = 0.0;
        for (int o = 0; o < size; o++) {
            double f = frequency[o];
            double nx = wrap(x * f) + offsetX[o];
            double ny = wrap(y * f) + offsetY[o];
            double nz = wrap(z * f) + offsetZ[o];
            int gridX = floor(nx);
            int gridY = floor(ny);
            int gridZ = floor(nz);
            double dx = nx - gridX;
            double dy = ny - gridY;
            double dz = nz - gridZ;
            char[] pair = pairs[o];
            int columns = pair[gridX & 0xFF];
            double noise = corners(gradients[o], pair[(columns & 0xFF) + gridY & 0xFF], pair[(columns >> 8) + gridY & 0xFF],
                    gridZ, dx, dy, dz, fade(dx), fade(dy), fade(dz));
            sum += amplitude[o] * noise * weight[o];
        }
        return sum;
    }

    /** {@code PerlinNoise.getValue(x, 0, z)}. */
    double plane(double x, double z) {
        double sum = 0.0;
        for (int o = 0; o < size; o++) {
            double f = frequency[o];
            double nx = wrap(x * f) + offsetX[o];
            double nz = wrap(z * f) + offsetZ[o];
            int gridX = floor(nx);
            int gridZ = floor(nz);
            double dx = nx - gridX;
            double dz = nz - gridZ;
            char[] pair = planePairs[o];
            double noise = corners(gradients[o], pair[gridX & 0xFF], pair[gridX + 1 & 0xFF], gridZ,
                    dx, planeY[o], dz, fade(dx), planeFade[o], fade(dz));
            sum += amplitude[o] * noise * weight[o];
        }
        return sum;
    }

    /** Lattice coordinate X of octave {@code o} for an input already scaled and wrapped. */
    double latticeX(int o, double x) {
        return x + offsetX[o];
    }

    double latticeY(int o, double y) {
        return y + offsetY[o];
    }

    double latticeZ(int o, double z) {
        return z + offsetZ[o];
    }

    /** The hashes of the two grid columns west and east of a point, for {@link #value(int, int, int, int, double, double, double, double, double, double)}. */
    int columns(int o, int gridX) {
        return pairs[o][gridX & 0xFF];
    }

    /** One octave whose horizontal part is known: the grid columns, the position in the cell and the fades. */
    double value(int o, int columns, int gridY, int gridZ, double dx, double smearedY, double dz,
                 double fadeX, double fadeY, double fadeZ) {
        char[] pair = pairs[o];
        return corners(gradients[o], pair[(columns & 0xFF) + gridY & 0xFF], pair[(columns >> 8) + gridY & 0xFF], gridZ,
                dx, smearedY, dz, fadeX, fadeY, fadeZ);
    }

    /**
     * Vanilla's {@code sampleAndLerp} from the hashes of the four vertical grid edges ({@code west} and {@code east}
     * hold the lower one in the low byte and the upper one in the high byte).
     */
    private static double corners(byte[] gradients, int west, int east, int gridZ, double dx, double dy, double dz,
                                  double fadeX, double fadeY, double fadeZ) {
        double[] g = GRADIENTS;
        int westLow = gradients[(west & 0xFF) + gridZ & 0xFF];
        int eastLow = gradients[(east & 0xFF) + gridZ & 0xFF];
        int westHigh = gradients[(west >> 8) + gridZ & 0xFF];
        int eastHigh = gradients[(east >> 8) + gridZ & 0xFF];
        double dx1 = dx - 1.0;
        double dy1 = dy - 1.0;
        double dz1 = dz - 1.0;
        int a = (westLow & 15) << 2;
        int b = (eastLow & 15) << 2;
        int c = (westHigh & 15) << 2;
        int d = (eastHigh & 15) << 2;
        double low0 = g[a] * dx + g[a + 1] * dy + g[a + 2] * dz;
        double low1 = g[b] * dx1 + g[b + 1] * dy + g[b + 2] * dz;
        double high0 = g[c] * dx + g[c + 1] * dy1 + g[c + 2] * dz;
        double high1 = g[d] * dx1 + g[d + 1] * dy1 + g[d + 2] * dz;
        double low = low0 + fadeX * (low1 - low0);
        double high = high0 + fadeX * (high1 - high0);
        double near = low + fadeY * (high - low);
        a = westLow >> 2 & 60;
        b = eastLow >> 2 & 60;
        c = westHigh >> 2 & 60;
        d = eastHigh >> 2 & 60;
        low0 = g[a] * dx + g[a + 1] * dy + g[a + 2] * dz1;
        low1 = g[b] * dx1 + g[b + 1] * dy + g[b + 2] * dz1;
        high0 = g[c] * dx + g[c + 1] * dy1 + g[c + 2] * dz1;
        high1 = g[d] * dx1 + g[d + 1] * dy1 + g[d + 2] * dz1;
        low = low0 + fadeX * (low1 - low0);
        high = high0 + fadeX * (high1 - high0);
        double far = low + fadeY * (high - low);
        return near + fadeZ * (far - near);
    }
}
