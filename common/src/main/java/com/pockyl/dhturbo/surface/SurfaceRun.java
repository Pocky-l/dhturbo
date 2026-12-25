package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialSystem;

import com.pockyl.dhturbo.world.version.WorldgenApi;

import org.jetbrains.annotations.Nullable;

/**
 * Runs a {@link SurfaceProgram} block by block. What depends on the column only (surface depth, noises, slope,
 * preliminary surface) is computed when a rule first asks for it and kept until the next column.
 * <p>
 * Not thread-safe: one per thread.
 */
final class SurfaceRun {
    /** The game's own rules and conditions, for the parts of a rule set the program does not know. */
    interface Foreign {
        void column(int x, int z);

        void block(int stoneAbove, int stoneBelow, int waterHeight, int x, int y, int z);

        @Nullable
        BlockState rule(int index, int x, int y, int z);

        boolean condition(int index);
    }

    private final SurfaceProgram program;
    private final MaterialSystem system;
    private final PreliminarySurface preliminary;
    private final Foreign foreign;
    private final int seaLevel;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private VanillaSurface.Heights heights;
    private int x;
    private int z;
    /** Stands for the current column in the caches below. */
    private int column;
    private int surfaceDepth;
    private int secondaryColumn;
    private double secondary;
    private int minSurfaceColumn;
    private int minSurface;
    private int steepColumn;
    private boolean steep;
    private final int[] noiseColumn;
    private final double[] noiseValue;
    private int foreignColumn;
    private Holder<Biome> biome;
    private int[] code;
    private int repeats;

    SurfaceRun(SurfaceProgram program, MaterialSystem system, PreliminarySurface preliminary, int seaLevel, Foreign foreign) {
        this.program = program;
        this.system = system;
        this.preliminary = preliminary;
        this.seaLevel = seaLevel;
        this.foreign = foreign;
        this.noiseColumn = new int[program.noises.length];
        this.noiseValue = new double[program.noises.length];
    }

    void column(int x, int z, VanillaSurface.Heights heights) {
        this.x = x;
        this.z = z;
        this.heights = heights;
        column++;
        surfaceDepth = system.getSurfaceDepth(x, z);
    }

    /** The lowest block of the column the surface rules reach, as {@code MaterialRuleContext} computes it. */
    int minSurfaceLevel() {
        if (minSurfaceColumn != column) {
            minSurfaceColumn = column;
            minSurface = preliminary.at(x, z) + surfaceDepth - 8;
        }
        return minSurface;
    }

    /**
     * The block the rules put at height {@code y} of the column, or null.
     *
     * @param above blocks of rock from the open block above down to this one
     * @param below blocks of rock from this one down to the open block below
     * @param water first Y above the water over the block, {@code Integer.MIN_VALUE} without water
     */
    @Nullable
    BlockState block(Holder<Biome> biome, int y, int above, int below, int water) {
        if (biome != this.biome) {
            this.biome = biome;
            this.code = program.of(biome);
        }
        int[] code = this.code;
        int at = code[0];
        boolean synced = false;
        // Every test on the way is a threshold: it keeps its answer down to some block.
        int same = Integer.MAX_VALUE;
        while (true) {
            int a = code[at + 1];
            int b = code[at + 2];
            int c = code[at + 3];
            boolean holds;
            switch (code[at]) {
                case SurfaceProgram.RETURN -> {
                    repeats = same;
                    return a < 0 ? null : program.states[a];
                }
                case SurfaceProgram.BAND -> {
                    same = 0;
                    repeats = 0;
                    BlockState band = system.getBand(x, y, z);
                    if (band != null) {
                        return band;
                    }
                    holds = false;
                }
                case SurfaceProgram.DEPTH_ABOVE -> {
                    int spare = depthLimit(a, b, c) - above;
                    holds = spare >= 0;
                    if (holds) {
                        same = Math.min(same, spare);
                    }
                }
                case SurfaceProgram.DEPTH_BELOW -> {
                    int excess = below - depthLimit(a, b, c);
                    holds = excess <= 0;
                    if (!holds) {
                        same = Math.min(same, excess - 1);
                    }
                }
                case SurfaceProgram.NOISE -> {
                    double value = noise(a);
                    SurfaceProgram.Limits limits = program.limits[b];
                    holds = value >= limits.min() && value <= limits.max();
                }
                case SurfaceProgram.NOISE_3D -> {
                    same = 0;
                    double value = program.noises[a].get(x, y, z);
                    SurfaceProgram.Limits limits = program.limits[b];
                    holds = value >= limits.min() && value <= limits.max();
                }
                case SurfaceProgram.HOLE -> holds = surfaceDepth <= 0;
                case SurfaceProgram.STEEP -> holds = steep();
                case SurfaceProgram.TEMPERATURE -> {
                    same = 0;
                    holds = WorldgenApi.coldEnoughToSnow(biome.value(), pos.set(x, y, z), seaLevel);
                }
                case SurfaceProgram.ABOVE_PRELIMINARY -> {
                    int lowest = minSurfaceLevel();
                    holds = y >= lowest;
                    if (holds) {
                        same = below(same, y, lowest);
                    }
                }
                case SurfaceProgram.WATER, SurfaceProgram.Y_ABOVE -> {
                    boolean dry = code[at] == SurfaceProgram.WATER && water == Integer.MIN_VALUE;
                    int lowest = (code[at] == SurfaceProgram.WATER ? water : 0) + a + surfaceDepth * b;
                    // With the stone depth added, all blocks of a run of rock compare the same height.
                    holds = dry || y + (c != 0 ? above : 0) >= lowest;
                    if (holds && !dry && c == 0) {
                        same = below(same, y, lowest);
                    }
                }
                case SurfaceProgram.GRADIENT -> {
                    SurfaceProgram.Gradient gradient = program.gradients[a];
                    if (y <= gradient.trueBelow()) {
                        holds = true;
                    } else if (y >= gradient.falseAbove()) {
                        holds = false;
                        same = below(same, y, Math.max(gradient.falseAbove(), gradient.trueBelow() + 1));
                    } else {
                        same = 0;
                        holds = random(gradient, y);
                    }
                }
                case SurfaceProgram.FOREIGN_CONDITION -> {
                    same = 0;
                    synced = synced || sync(y, above, below, water);
                    holds = foreign.condition(a);
                }
                case SurfaceProgram.FOREIGN_RULE -> {
                    same = 0;
                    repeats = 0;
                    synced = synced || sync(y, above, below, water);
                    BlockState state = foreign.rule(a, x, y, z);
                    if (state != null) {
                        return state;
                    }
                    holds = false;
                }
                default -> throw new IllegalStateException("Unknown surface operation " + code[at]);
            }
            at = code[holds ? at + 4 : at + 5];
        }
    }

    /**
     * How many of the blocks right below the last one get the same answer, as long as they belong to the same run of
     * rock and have the same biome: everything the rules looked at still compares the same way there. Whole stretches of
     * a cavern wall or cliff are one answer.
     */
    int repeats() {
        return repeats;
    }

    /** {@code same}, but not beyond the block at {@code lowest}. */
    private static int below(int same, int y, int lowest) {
        // As long: without any ground the preliminary surface is at the end of the ints.
        long distance = (long) y - lowest;
        return distance < same ? (int) distance : same;
    }

    private boolean sync(int y, int above, int below, int water) {
        if (foreignColumn != column) {
            foreignColumn = column;
            foreign.column(x, z);
        }
        foreign.block(above, below, water, x, y, z);
        return true;
    }

    private int depthLimit(int offset, int addSurfaceDepth, int secondaryRange) {
        int limit = 1 + offset + (addSurfaceDepth != 0 ? surfaceDepth : 0);
        if (secondaryRange != 0) {
            if (secondaryColumn != column) {
                secondaryColumn = column;
                secondary = system.getSurfaceSecondary(x, z);
            }
            limit += (int) Mth.map(secondary, -1.0, 1.0, 0.0, secondaryRange);
        }
        return limit;
    }

    private double noise(int index) {
        if (noiseColumn[index] != column) {
            noiseColumn[index] = column;
            noiseValue[index] = program.noises[index].get(x, 0.0, z);
        }
        return noiseValue[index];
    }

    /** A rise of 4 blocks towards south or west over the two neighbours, which stop at the edge of the chunk. */
    private boolean steep() {
        if (steepColumn != column) {
            steepColumn = column;
            int north = (z & 15) == 0 ? z : z - 1;
            int south = (z & 15) == 15 ? z : z + 1;
            steep = heights.at(x, south) >= heights.at(x, north) + 4;
            if (!steep) {
                int west = (x & 15) == 0 ? x : x - 1;
                int east = (x & 15) == 15 ? x : x + 1;
                steep = heights.at(west, z) >= heights.at(east, z) + 4;
            }
        }
        return steep;
    }

    private boolean random(SurfaceProgram.Gradient gradient, int y) {
        return (double) gradient.random().at(x, y, z).nextFloat()
                < Mth.map((double) y, gradient.trueBelow(), gradient.falseAbove(), 1.0, 0.0);
    }
}
