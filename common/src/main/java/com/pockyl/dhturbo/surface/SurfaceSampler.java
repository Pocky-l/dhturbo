package com.pockyl.dhturbo.surface;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;

import com.pockyl.dhturbo.compat.C2me;
import com.pockyl.dhturbo.terrain.CpuTerrainBackend;
import com.pockyl.dhturbo.terrain.DensityFunctionResolver;
import com.pockyl.dhturbo.terrain.TerrainBackend;
import com.pockyl.dhturbo.world.version.WorldgenApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Finds the terrain surface of a noise-based world without generating chunks.
 * <p>
 * Three things make it cheap compared to marching the final density from the top of the world:
 * <ul>
 *     <li>the density is sampled only on vanilla's cell corners (every {@code cellHeight} blocks) and the surface is
 *     found by linear interpolation between them, which is exactly how vanilla interpolates terrain;</li>
 *     <li>2D parts of the density are cached per column ({@link ColumnCachingVisitor});</li>
 *     <li>caves are removed ({@link CaveStripper}) and the search starts at the height of the previous column, so a
 *     typical column needs two or three probes.</li>
 * </ul>
 * <p>
 * The density probed is the one inside vanilla's {@code interpolated} marker, not the final density: vanilla
 * interpolates that value between cell corners and only then squeezes (and clamps) it, which keeps the sign but bends
 * the values. Interpolating the squeezed final density put the surface up to several blocks off between corners.
 * When a world's final density is not a sign-keeping function of a single interpolated value (checked on sample
 * points), the final density is used.
 * <p>
 * Thread-safe: every thread gets its own copy of the cached density function.
 */
public final class SurfaceSampler {
    private final NoiseBinder binder;
    private final RandomState randomState;
    private final BiomeSource biomeSource;
    private final ThreadLocal<ColumnNoises> noises;
    /**
     * The same value with caves, as vanilla interpolates it: below the surface it carries the cave noises, which pull
     * the surface between cell corners. Only used inside the cell the cave-free search found.
     */
    private final ThreadLocal<DensityFunction> realDensity;
    /**
     * The final density (without caves) computed from a given interpolated value: the world's final density with its
     * {@code interpolated} marker replaced by {@link Probe}. Null when the probed value is the final density itself.
     */
    private final ThreadLocal<Probe> finalFromProbe;
    private final int minY;
    private final int maxY;
    private final int cellHeight;
    private final int cellWidth;
    private final int seaLevel;

    public SurfaceSampler(RegistryAccess registries, NoiseGeneratorSettings settings, BiomeSource biomeSource, long seed) {
        this(registries, settings, biomeSource, seed, NoiseBinder.NONE);
    }

    /** @param binder prepares the random states built here like the level's own one (terrain mods that need it) */
    public SurfaceSampler(RegistryAccess registries, NoiseGeneratorSettings settings, BiomeSource biomeSource, long seed,
                          NoiseBinder binder) {
        this.binder = binder;
        NoiseRouter router = settings.noiseRouter();
        Registry<DensityFunction> functions = registries.registryOrThrow(Registries.DENSITY_FUNCTION);
        DensityFunction surfaceDensity = CaveStripper.strip(functions, router.finalDensity());
        // Same seed and settings apart from the final density: noises are wired identically to the real world.
        NoiseGeneratorSettings surfaceSettings = withFinalDensity(settings, surfaceDensity);
        this.randomState = RandomState.create(surfaceSettings, registries.lookupOrThrow(Registries.NOISE), seed);
        binder.bind(randomState);
        this.biomeSource = biomeSource;
        // Wired as vanilla does it: C2ME's compiled router cannot be rewritten with our column caches.
        NoiseRouter wiredRouter = DensityFunctionResolver.resolveUncompiledRouter(randomState, surfaceSettings, seed);
        DensityFunction strippedFinal = wiredRouter.finalDensity();
        DensityFunction wired = signal(strippedFinal, settings.noiseSettings());
        this.noises = ThreadLocal.withInitial(() -> new ColumnNoises(wired, wiredRouter));
        // With caves the final density holds more interpolated values (noodle caves have their own, and vanilla adds
        // them per block, outside the terrain's). The terrain's is the one that loses its caves the same way.
        DensityFunction realInner = null;
        List<DensityFunction> stripped = interpolated(surfaceDensity);
        if (wired != strippedFinal && stripped.size() == 1) {
            for (DensityFunction candidate : interpolated(router.finalDensity())) {
                if (CaveStripper.strip(functions, candidate).equals(stripped.get(0))) {
                    realInner = candidate;
                    break;
                }
            }
        }
        NoiseGeneratorSettings realSettings = withFinalDensity(settings, realInner != null ? realInner : router.finalDensity());
        RandomState realState = RandomState.create(realSettings, registries.lookupOrThrow(Registries.NOISE), seed);
        binder.bind(realState);
        NoiseRouter realRouter = DensityFunctionResolver.resolveUncompiledRouter(realState, realSettings, seed);
        DensityFunction realWired = realRouter.finalDensity();
        this.realDensity = ThreadLocal.withInitial(() -> DensityFunctionResolver.safeMapAll(
                realWired, new ColumnCachingVisitor(), realState, realSettings, seed));
        this.finalFromProbe = wired != strippedFinal && realInner != null
                ? ThreadLocal.withInitial(() -> Probe.into(strippedFinal))
                : null;
        NoiseSettings noise = settings.noiseSettings();
        this.minY = noise.minY();
        this.maxY = noise.minY() + noise.height();
        this.cellHeight = noise.getCellHeight();
        this.cellWidth = noise.getCellWidth();
        this.seaLevel = settings.seaLevel();
    }

    @SuppressWarnings("deprecation") // disableMobGeneration has to be copied over to rebuild the settings record
    private static NoiseGeneratorSettings withFinalDensity(NoiseGeneratorSettings settings, DensityFunction finalDensity) {
        NoiseRouter changed = WorldgenApi.withFinalDensity(settings.noiseRouter(), finalDensity);
        return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(),
                changed, settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(),
                settings.disableMobGeneration(), settings.aquifersEnabled(), settings.oreVeinsEnabled(),
                settings.useLegacyRandomSource());
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    public int seaLevel() {
        return seaLevel;
    }

    /**
     * Returns the Y of the first non-solid block above the terrain at the column, like a {@code OCEAN_FLOOR_WG}
     * heightmap (water is not solid). {@code hintY} is where the search starts: the height of a nearby column.
     */
    public int surfaceHeight(int x, int z, int hintY) {
        DensityFunction function = noises.get().density;
        int y = Mth.clamp(Math.floorDiv(hintY - minY, cellHeight) * cellHeight + minY, minY, maxY - cellHeight);
        double value = function.compute(new DensityFunction.SinglePointContext(x, y, z));
        if (value > 0) {
            while (true) {
                int above = y + cellHeight;
                if (above >= maxY) {
                    return maxY;
                }
                double aboveValue = function.compute(new DensityFunction.SinglePointContext(x, above, z));
                if (aboveValue <= 0) {
                    return crossing(y, value, aboveValue);
                }
                y = above;
                value = aboveValue;
            }
        }
        while (true) {
            int below = y - cellHeight;
            if (below < minY) {
                return minY;
            }
            double belowValue = function.compute(new DensityFunction.SinglePointContext(x, below, z));
            if (belowValue > 0) {
                return crossing(below, belowValue, value);
            }
            y = below;
            value = belowValue;
        }
    }

    private static final KeyDispatchDataCodec<? extends DensityFunction> INTERPOLATED =
            DensityFunctions.interpolated(DensityFunctions.zero()).codec();
    private static final int SIGNAL_CHECKS = 256;

    /**
     * The value vanilla interpolates between cell corners, if the final density is a sign-keeping function of it
     * (vanilla: {@code min(squeeze(0.64 * interpolated(...)), caves)} with caves stripped); otherwise the final density.
     */
    public static List<DensityFunction> interpolated(DensityFunction function) {
        List<DensityFunction> interpolated = new ArrayList<>();
        function.mapAll(node -> {
            if (node instanceof DensityFunctions.MarkerOrMarked marker && marker.codec() == INTERPOLATED) {
                interpolated.add(marker.wrapped());
            }
            return node;
        });
        return interpolated;
    }

    private static DensityFunction signal(DensityFunction finalDensity, NoiseSettings noise) {
        List<DensityFunction> interpolated = interpolated(finalDensity);
        if (interpolated.size() != 1) {
            return finalDensity;
        }
        DensityFunction inner = interpolated.get(0);
        DensityFunction plainFinal = finalDensity.mapAll(new ColumnCachingVisitor());
        DensityFunction plainInner = inner.mapAll(new ColumnCachingVisitor());
        Random random = new Random(1);
        for (int i = 0; i < SIGNAL_CHECKS; i++) {
            int x = random.nextInt(60_000) - 30_000;
            int z = random.nextInt(60_000) - 30_000;
            int y = noise.minY() + random.nextInt(noise.height());
            DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, y, z);
            double outer = plainFinal.compute(point);
            if (Math.abs(outer) > 1e-9 && Math.signum(outer) != Math.signum(plainInner.compute(point))) {
                return finalDensity;
            }
        }
        return inner;
    }

    /** A density function rewritten with this mod's column caches (for comparisons). */
    public static DensityFunction columnCached(DensityFunction function) {
        return function.mapAll(new ColumnCachingVisitor());
    }

    /** The probed density at a block: positive is solid. Only meaningful on cell corners. */
    public double density(int x, int y, int z) {
        return noises.get().density.compute(new DensityFunction.SinglePointContext(x, y, z));
    }

    /** The interpolated density with caves at a cell corner, as vanilla interpolates it. */
    public double realDensity(int x, int y, int z) {
        return realDensity.get().compute(new DensityFunction.SinglePointContext(x, y, z));
    }

    /**
     * The final density at a block as chunk generation computes it, without caves: the interpolated value is
     * interpolated trilinearly between the cell corners ({@code corners} gives their {@link #realDensity}, usually
     * cached by the caller) and then goes through the rest of the final density. Positive is solid.
     */
    public double blockDensity(int x, int y, int z, CornerSource corners) {
        if (finalFromProbe == null) {
            // The final density is probed directly; caves are not part of it.
            return density(x, y, z);
        }
        int x0 = Math.floorDiv(x, cellWidth) * cellWidth;
        int y0 = Math.floorDiv(y - minY, cellHeight) * cellHeight + minY;
        int z0 = Math.floorDiv(z, cellWidth) * cellWidth;
        double fx = (double) (x - x0) / cellWidth;
        double fy = (double) (y - y0) / cellHeight;
        double fz = (double) (z - z0) / cellWidth;
        int x1 = x0 + cellWidth;
        int y1 = y0 + cellHeight;
        int z1 = z0 + cellWidth;
        double value = Mth.lerp3(fx, fy, fz,
                corners.at(x0, y0, z0), corners.at(x1, y0, z0), corners.at(x0, y1, z0), corners.at(x1, y1, z0),
                corners.at(x0, y0, z1), corners.at(x1, y0, z1), corners.at(x0, y1, z1), corners.at(x1, y1, z1));
        Probe probe = finalFromProbe.get();
        probe.value = value;
        return probe.function.compute(new DensityFunction.SinglePointContext(x, y, z));
    }

    /**
     * The final density at a block from the value interpolated there between cell corners' {@link #realDensity}
     * (when the world's final density cannot be split that way, {@link #realDensity} already is the final density and
     * the value is returned as it is). Positive is solid.
     */
    public double finalDensity(double interpolated, int x, int y, int z) {
        if (finalFromProbe == null) {
            return interpolated;
        }
        Probe probe = finalFromProbe.get();
        probe.value = interpolated;
        return probe.function.compute(new DensityFunction.SinglePointContext(x, y, z));
    }

    /** Interpolated values at cell corners, see {@link #blockDensity}. */
    @FunctionalInterface
    public interface CornerSource {
        double at(int x, int y, int z);
    }

    /** One thread's terrain density and climate, sharing the caches of what they have in common. */
    private static final class ColumnNoises {
        final DensityFunction density;
        final Climate.Sampler climate;

        ColumnNoises(DensityFunction wired, NoiseRouter router) {
            ColumnCachingVisitor visitor = new ColumnCachingVisitor();
            this.density = wired.mapAll(visitor);
            this.climate = new Climate.Sampler(router.temperature().mapAll(visitor), router.vegetation().mapAll(visitor),
                    router.continents().mapAll(visitor), router.erosion().mapAll(visitor),
                    router.depth().mapAll(visitor), router.ridges().mapAll(visitor), List.of());
        }
    }

    /** Stands in for the interpolated value inside a final density; holds the value to use. */
    private static final class Probe implements DensityFunction {
        private double value;
        private DensityFunction function;

        static Probe into(DensityFunction finalDensity) {
            Probe probe = new Probe();
            probe.function = finalDensity.mapAll(node -> node instanceof DensityFunctions.MarkerOrMarked marker
                    && marker.codec() == INTERPOLATED ? probe : node).mapAll(new ColumnCachingVisitor());
            return probe;
        }

        @Override
        public double compute(FunctionContext context) {
            return value;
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
            return -1e6;
        }

        @Override
        public double maxValue() {
            return 1e6;
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException("Probes are not serializable");
        }
    }

    /** Vanilla cell width: the density is interpolated between corners this many blocks apart horizontally. */
    public int cellWidth() {
        return cellWidth;
    }

    public int cellHeight() {
        return cellHeight;
    }

    /** Evaluates the unstripped (real) density at a single block position for secondary surface checks. */
    public double finalDensity(int x, int y, int z) {
        return realDensity.get().compute(new DensityFunction.SinglePointContext(x, y, z));
    }

    /** Returns a shared {@link TerrainBackend} backed by this sampler. */
    public TerrainBackend asBackend() {
        return new CpuTerrainBackend(this);
    }

    /** Prepares further random states of this world (structures) like the sampler's own. */
    public NoiseBinder binder() {
        return binder;
    }

    /** The world's noises (same seed and wiring as the real world; the final density has no caves). */
    public RandomState randomState() {
        return randomState;
    }

    /** Biome of a quart (4x4x4 blocks), as chunk generation stores it. */
    public Holder<Biome> noiseBiome(int quartX, int quartY, int quartZ) {
        return biomeSource.getNoiseBiome(quartX, quartY, quartZ, noises.get().climate);
    }

    /** Biome at the given block, sampled the way chunk generation does. */
    public Holder<Biome> biome(int x, int y, int z) {
        return biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z),
                noises.get().climate);
    }

    /** First non-solid Y between a solid cell corner {@code lowY} and the non-solid corner above it. */
    private int crossing(int lowY, double lowValue, double highValue) {
        double blocks = lowValue / (lowValue - highValue) * cellHeight;
        return lowY + Math.min(cellHeight, (int) Math.ceil(blocks));
    }
}
