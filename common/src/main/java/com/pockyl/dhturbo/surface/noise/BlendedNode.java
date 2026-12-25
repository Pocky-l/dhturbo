package com.pockyl.dhturbo.surface.noise;

import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/**
 * Vanilla's {@link BlendedNoise}, the base 3D noise of the terrain: 8 octaves choose between two noises of 16. It is most
 * of the cost of a density, so a column's octaves are prepared once for all its heights, and the last few heights keep
 * what they computed. The big, slow octaves alone already bound the value; only an exact value needs all of them,
 * summed up in vanilla's order.
 */
final class BlendedNode extends Node {
    private static final int MAIN_OCTAVES = 8;
    private static final int LIMIT_OCTAVES = 16;
    /**
     * An octave is a weighted mean of sums of two of the distances to its grid cell's corners, each up to 1 (with room for
     * vanilla's 1e-7 in the smearing). The weighted mean of a distance is up to 1/2, unless its axis is smeared.
     */
    private static final double SMEARED_LIMIT = 2.001;
    private static final double OCTAVE_LIMIT = 1.501;
    /** Far above the rounding of 16 additions of numbers up to 2, far below anything that matters. */
    private static final double ROUNDING = 1e-10;
    /** Limit octaves counted from the biggest that a bound uses, by stage. */
    private static final int[] STAGE_OCTAVES = {0, 4, 8};
    /** The stage from which the choice between the two limits is known. */
    private static final int MAIN_STAGE = 2;
    private static final double SMEAR_ROUNDING = 1.0E-7F;
    /** Heights of a column whose octaves are kept. */
    private static final int SLOTS = 8;

    /**
     * The noise's tables, shared by all threads.
     *
     * @param open by number of octaves left out, from the smallest: how far from zero their sum can be
     */
    record Tables(Octaves main, Octaves min, Octaves max, double scaleXZ, double scaleY, double factorXZ, double factorY,
                  double smear, double[] open) {
        /** Null when the noise is not built the way vanilla builds it. */
        static Tables of(BlendedNoise noise) {
            Octaves main = octaves(noise.mainNoise, MAIN_OCTAVES);
            Octaves min = octaves(noise.minLimitNoise, LIMIT_OCTAVES);
            Octaves max = octaves(noise.maxLimitNoise, LIMIT_OCTAVES);
            if (main == null || min == null || max == null) {
                return null;
            }
            double smear = noise.yMultiplier * noise.smearScaleMultiplier;
            double[] open = new double[LIMIT_OCTAVES + 1];
            open[0] = ROUNDING;
            for (int o = 0; o < LIMIT_OCTAVES; o++) {
                // Steps longer than a grid cell smear nothing.
                double limit = smear * HALVES[o] > 1.001 ? OCTAVE_LIMIT : SMEARED_LIMIT;
                open[o + 1] = open[o] + limit / HALVES[o] / 65536.0;
            }
            return new Tables(main, min, max, noise.xzMultiplier, noise.yMultiplier, noise.xzFactor, noise.yFactor,
                    smear, open);
        }

        private static Octaves octaves(PerlinNoise noise, int count) {
            if (noise.noiseLevels.length != count) {
                return null;
            }
            ImprovedNoise[] levels = new ImprovedNoise[count];
            for (int i = 0; i < count; i++) {
                levels[i] = noise.getOctaveNoise(i);
                if (levels[i] == null) {
                    return null;
                }
            }
            return Octaves.of(levels);
        }
    }

    /** Octaves of one of the three noises with everything that is the same all along the current column. */
    private static final class Column {
        private final Octaves octaves;
        /** Octaves from this one up are prepared. */
        private int ready;
        private final int[] columns;
        private final int[] gridZ;
        private final double[] dx;
        private final double[] dz;
        private final double[] fadeX;
        private final double[] fadeZ;

        Column(Octaves octaves) {
            this.octaves = octaves;
            int size = octaves.size;
            this.ready = size;
            this.columns = new int[size];
            this.gridZ = new int[size];
            this.dx = new double[size];
            this.dz = new double[size];
            this.fadeX = new double[size];
            this.fadeZ = new double[size];
        }

        private void prepare(int from, double x, double z) {
            while (ready > from) {
                int o = --ready;
                double scale = HALVES[o];
                double nx = octaves.latticeX(o, Octaves.wrap(x * scale));
                double nz = octaves.latticeZ(o, Octaves.wrap(z * scale));
                int gridX = Octaves.floor(nx);
                int grid = Octaves.floor(nz);
                columns[o] = octaves.columns(o, gridX);
                gridZ[o] = grid;
                double inX = nx - gridX;
                double inZ = nz - grid;
                dx[o] = inX;
                dz[o] = inZ;
                fadeX[o] = Octaves.fade(inX);
                fadeZ[o] = Octaves.fade(inZ);
            }
        }

        /** {@code ImprovedNoise.noise(x, wrap(y), z, smear, y)} of octave {@code o}; {@code y} and smear unscaled. */
        private double noise(int o, double y, double smear) {
            double scale = HALVES[o];
            double top = y * scale;
            double ny = octaves.latticeY(o, Octaves.wrap(top));
            int gridY = Octaves.floor(ny);
            double dy = ny - gridY;
            double step = smear * scale;
            double smeared = dy;
            if (step != 0.0) {
                double within = top >= 0.0 && top < dy ? top : dy;
                smeared = dy - (double) Octaves.floor(within / step + SMEAR_ROUNDING) * step;
            }
            return octaves.value(o, columns[o], gridY, gridZ[o], dx[o], smeared, dz[o], fadeX[o],
                    Octaves.fade(dy), fadeZ[o]);
        }
    }

    /** What is known about one height of the current column. */
    private static final class Slot {
        private int y;
        private boolean used;
        private boolean exact;
        private double value;
        private boolean chosen;
        private double choice;
        private final double[] min = new double[LIMIT_OCTAVES];
        private final double[] max = new double[LIMIT_OCTAVES];
        /** Octaves from this one up are computed. */
        private int minReady;
        private int maxReady;
    }

    /** 1, 1/2, 1/4... : the scale of each octave; its weight is the inverse. */
    private static final double[] HALVES = new double[LIMIT_OCTAVES];

    static {
        double half = 1.0;
        for (int i = 0; i < LIMIT_OCTAVES; i++) {
            HALVES[i] = half;
            half /= 2.0;
        }
    }

    private final Tables tables;
    private final Column main;
    private final Column min;
    private final Column max;
    private final Slot[] slots = new Slot[SLOTS];
    private int columnX = Integer.MIN_VALUE;
    private int columnZ = Integer.MIN_VALUE;
    private double limitX;
    private double limitZ;

    BlendedNode(Tables tables) {
        super(false, true, true);
        this.tables = tables;
        this.main = new Column(tables.main);
        this.min = new Column(tables.min);
        this.max = new Column(tables.max);
        for (int i = 0; i < SLOTS; i++) {
            slots[i] = new Slot();
        }
    }

    private Slot slot(int x, int y, int z) {
        if (x != columnX || z != columnZ) {
            columnX = x;
            columnZ = z;
            limitX = (double) x * tables.scaleXZ;
            limitZ = (double) z * tables.scaleXZ;
            main.ready = MAIN_OCTAVES;
            min.ready = LIMIT_OCTAVES;
            max.ready = LIMIT_OCTAVES;
            for (Slot slot : slots) {
                slot.used = false;
            }
        }
        Slot slot = slots[y * 0x9E3779B1 >>> 29];
        if (!slot.used || slot.y != y) {
            slot.used = true;
            slot.y = y;
            slot.exact = false;
            slot.chosen = false;
            slot.minReady = LIMIT_OCTAVES;
            slot.maxReady = LIMIT_OCTAVES;
        }
        return slot;
    }

    /** Where between the two limits the value lies: 0 and below is the first, 1 and above the second. */
    private double choice(Slot slot) {
        if (!slot.chosen) {
            double y = (double) slot.y * tables.scaleY / tables.factorY;
            double smear = tables.smear / tables.factorY;
            main.prepare(0, limitX / tables.factorXZ, limitZ / tables.factorXZ);
            double sum = 0.0;
            for (int o = 0; o < MAIN_OCTAVES; o++) {
                sum += main.noise(o, y, smear) / HALVES[o];
            }
            slot.choice = (sum / 10.0 + 1.0) / 2.0;
            slot.chosen = true;
        }
        return slot.choice;
    }

    /** The first limit's octaves from {@code from} up, summed in vanilla's order. */
    private double min(Slot slot, int from) {
        min.prepare(from, limitX, limitZ);
        double y = (double) slot.y * tables.scaleY;
        while (slot.minReady > from) {
            int o = --slot.minReady;
            slot.min[o] = min.noise(o, y, tables.smear) / HALVES[o];
        }
        return sum(slot.min, from);
    }

    private double max(Slot slot, int from) {
        max.prepare(from, limitX, limitZ);
        double y = (double) slot.y * tables.scaleY;
        while (slot.maxReady > from) {
            int o = --slot.maxReady;
            slot.max[o] = max.noise(o, y, tables.smear) / HALVES[o];
        }
        return sum(slot.max, from);
    }

    private static double sum(double[] octaves, int from) {
        double sum = 0.0;
        for (int o = from; o < LIMIT_OCTAVES; o++) {
            sum += octaves[o];
        }
        return sum;
    }

    @Override
    double compute(int x, int y, int z) {
        Slot slot = slot(x, y, z);
        if (!slot.exact) {
            double choice = choice(slot);
            double first = choice >= 1.0 ? 0.0 : min(slot, 0);
            double second = choice <= 0.0 ? 0.0 : max(slot, 0);
            slot.value = between(choice, first, second);
            slot.exact = true;
        }
        return slot.value;
    }

    private static double between(double choice, double first, double second) {
        double from = first / 512.0;
        double to = second / 512.0;
        return (choice < 0.0 ? from : choice > 1.0 ? to : from + choice * (to - from)) / 128.0;
    }

    @Override
    void computeBound(int x, int y, int z, int stage) {
        Slot slot = slot(x, y, z);
        if (slot.exact) {
            low = high = slot.value;
            return;
        }
        int octaves = STAGE_OCTAVES[stage];
        int from = LIMIT_OCTAVES - octaves;
        double open = tables.open[from];
        if (octaves == 0) {
            low = -open;
            high = open;
        } else if (stage < MAIN_STAGE && !slot.chosen) {
            double first = min(slot, from) / 65536.0;
            double second = max(slot, from) / 65536.0;
            low = Math.min(first, second) - open;
            high = Math.max(first, second) + open;
        } else {
            double choice = choice(slot);
            double middle = between(choice, choice >= 1.0 ? 0.0 : min(slot, from), choice <= 0.0 ? 0.0 : max(slot, from));
            low = middle - open;
            high = middle + open;
        }
    }
}
