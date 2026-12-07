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

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.compat.C2me;
import com.pockyl.dhturbo.platform.Platform;
import com.pockyl.dhturbo.surface.noise.BiomeIndex;
import com.pockyl.dhturbo.surface.noise.BiomeLookup;
import com.pockyl.dhturbo.surface.noise.DensityCompiler;
import com.pockyl.dhturbo.surface.noise.Node;
import com.pockyl.dhturbo.terrain.CpuTerrainBackend;
import com.pockyl.dhturbo.terrain.TerrainBackend;
import com.pockyl.dhturbo.world.version.WorldgenApi;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Finds the terrain surface of a noise-based world without generating chunks.
 * <p>
 * Three things make it cheap compared to marching the final density from the top of the world:
 * <ul>
 *     <li>the density is sampled only on vanilla's cell corners (every {@code cellHeight} blocks) and the surface is
 *     found by linear interpolation between them, which is exactly how vanilla interpolates terrain;</li>
 *     <li>the density is compiled ({@link DensityCompiler}): 2D parts are computed once per column, shared parts once per
 *     point, and the search only bounds the density where its sign is all that matters;</li>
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
 * Thread-safe: every thread gets its own copy of the compiled density functions.
 */
public final class SurfaceSampler {
    /** Sample points on which the compiled noise must agree with the world's own functions. */
    private static final int CHECKED_COLUMNS = 96;
    private static final int CHECKED_HEIGHTS = 4;

    private final NoiseBinder binder;
    private final RandomState randomState;
    private final BiomeSource biomeSource;
    private final ThreadLocal<Noises> noises;
    /** The final density is sign-keeping in the interpolated value whatever the place: no need to compute it. */
    private final boolean interpolatedSign;
    private final boolean interpolates;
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
        NoiseRouter wiredRouter = C2me.router(randomState, surfaceSettings, seed);
        DensityFunction strippedFinal = wiredRouter.finalDensity();
        DensityFunction wired = signal(strippedFinal, settings.noiseSettings());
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
        DensityFunction realWired = C2me.router(realState, realSettings, seed).finalDensity();
        Functions densities = new Functions(wired, realWired,
                wired != strippedFinal && realInner != null ? strippedFinal : null, wiredRouter);
        NoiseSettings noise = settings.noiseSettings();
        this.minY = noise.minY();
        this.maxY = noise.minY() + noise.height();
        this.cellHeight = noise.getCellHeight();
        this.cellWidth = noise.getCellWidth();
        this.seaLevel = settings.seaLevel();
        DensityCompiler compiler = new DensityCompiler();
        boolean compile = compiles(densities, compiler);
        BiomeIndex<Holder<Biome>> index = biomeIndex(densities, compiler, compile);
        this.noises = ThreadLocal.withInitial(() -> new Noises(densities, compiler, compile, biomeSource, index,
                randomState.sampler()));
        DensityCompiler.Around finalDensity = noises.get().finalDensity;
        this.interpolates = finalDensity != null;
        this.interpolatedSign = finalDensity != null && finalDensity.keepsSign();
    }

    /**
     * Whether the compiled functions give the original ones' values, checked on sample points: mods may have changed
     * what vanilla's functions do.
     */
    private boolean compiles(Functions functions, DensityCompiler compiler) {
        try {
            Noises compiled = new Noises(functions, compiler, true, biomeSource, null, randomState.sampler());
            Noises original = new Noises(functions, compiler, false, biomeSource, null, randomState.sampler());
            Random random = new Random(2);
            for (int i = 0; i < CHECKED_COLUMNS; i++) {
                int reach = i % 4 == 0 ? 20_000_000 : 30_000;
                int x = random.nextInt(2 * reach) - reach;
                int z = random.nextInt(2 * reach) - reach;
                for (int j = 0; j < CHECKED_HEIGHTS; j++) {
                    int y = minY + random.nextInt(maxY - minY);
                    if (!compiled.agrees(original, x, y, z)) {
                        DhTurbo.LOGGER.info("Compiled terrain noise differs from the world's own at {} {} {}: using the latter",
                                x, y, z);
                        return false;
                    }
                }
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            DhTurbo.LOGGER.warn("The world's terrain noise cannot be compiled, using it as it is", e);
            return false;
        }
    }

    @Nullable
    private BiomeIndex<Holder<Biome>> biomeIndex(Functions functions, DensityCompiler compiler, boolean compile) {
        try {
            BiomeIndex<Holder<Biome>> index = BiomeLookup.index(biomeSource);
            return index != null && new Noises(functions, compiler, compile, biomeSource, index, randomState.sampler())
                    .biomes.matchesSource(minY, maxY - minY) ? index : null;
        } catch (RuntimeException | LinkageError e) {
            DhTurbo.LOGGER.warn("The biome source's index cannot be read, asking the source itself", e);
            return null;
        }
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
        int y = Mth.clamp(Math.floorDiv(hintY - minY, cellHeight) * cellHeight + minY, minY, maxY - cellHeight);
        return noises.get().density.surface(x, y, z, minY, maxY, cellHeight);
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
        return noises.get().density.at(x, y, z);
    }

    /** The interpolated density with caves at a cell corner, as vanilla interpolates it. */
    public double realDensity(int x, int y, int z) {
        return noises.get().realDensity.at(x, y, z);
    }

    /**
     * The final density at a block as chunk generation computes it, without caves: the interpolated value is
     * interpolated trilinearly between the cell corners ({@code corners} gives their {@link #realDensity}, usually
     * cached by the caller) and then goes through the rest of the final density. Positive is solid.
     */
    public double blockDensity(int x, int y, int z, CornerSource corners) {
        DensityCompiler.Around finalDensity = noises.get().finalDensity;
        if (finalDensity == null) {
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
        return finalDensity.at(value, x, y, z);
    }

    /**
     * The final density at a block from the value interpolated there between cell corners' {@link #realDensity}
     * (when the world's final density cannot be split that way, {@link #realDensity} already is the final density and
     * the value is returned as it is). Positive is solid.
     */
    public double finalDensity(double interpolated, int x, int y, int z) {
        DensityCompiler.Around finalDensity = noises.get().finalDensity;
        return finalDensity == null ? interpolated : finalDensity.at(interpolated, x, y, z);
    }

    /** Whether the final density is a function of the value interpolated between corners' {@link #realDensity}. */
    boolean interpolates() {
        return interpolates;
    }

    /** Whether {@link #finalDensity} is above zero: the block is solid. */
    public boolean solid(double interpolated, int x, int y, int z) {
        return interpolatedSign && Math.abs(interpolated) > SIGN_LIMIT ? interpolated > 0
                : finalDensity(interpolated, x, y, z) > 0;
    }

    /** Below this the squeezing may round a density to zero. */
    private static final double SIGN_LIMIT = 1e-100;

    /** Interpolated values at cell corners, see {@link #blockDensity}. */
    @FunctionalInterface
    public interface CornerSource {
        double at(int x, int y, int z);
    }

    /**
     * The world's functions, wired.
     *
     * @param density       what the surface search probes, without caves
     * @param realDensity   the same value with caves, as vanilla interpolates it: below the surface it carries the cave
     *                      noises, which pull the surface between cell corners. Only used around the surface the
     *                      cave-free search found
     * @param finalDensity  the final density (without caves) around the interpolated value; null when the probed value is
     *                      the final density itself
     */
    private record Functions(DensityFunction density, DensityFunction realDensity, @Nullable DensityFunction finalDensity,
                             NoiseRouter router) {
    }

    /** One thread's densities and climate, sharing the caches of what they have in common. */
    private static final class Noises {
        final Node density;
        final Node realDensity;
        @Nullable
        final DensityCompiler.Around finalDensity;
        final Node[] climate;
        final BiomeLookup biomes;

        Noises(Functions functions, DensityCompiler compiler, boolean compile, BiomeSource source,
               @Nullable BiomeIndex<Holder<Biome>> index, Climate.Sampler world) {
            DensityCompiler.Session session = compiler.session();
            ColumnCachingVisitor visitor = new ColumnCachingVisitor();
            UnaryOperator<DensityFunction> cached = function -> function.mapAll(visitor);
            Function<DensityFunction, Node> node = compile ? session::compile
                    : function -> session.uncompiled(cached.apply(function));
            this.density = node.apply(functions.density);
            this.realDensity = node.apply(functions.realDensity);
            this.finalDensity = functions.finalDensity == null ? null
                    : compile ? compiler.around(functions.finalDensity)
                    : compiler.aroundUncompiled(functions.finalDensity, cached);
            NoiseRouter router = functions.router;
            DensityFunction[] parameters = {router.temperature(), router.vegetation(), router.continents(),
                    router.erosion(), router.depth(), router.ridges()};
            this.climate = new Node[parameters.length];
            for (int i = 0; i < parameters.length; i++) {
                climate[i] = compile ? session.compileForColumns(parameters[i]) : node.apply(parameters[i]);
                parameters[i] = session.asFunction(climate[i], parameters[i]);
            }
            Climate.Sampler sampler = new Climate.Sampler(parameters[0], parameters[1], parameters[2], parameters[3],
                    parameters[4], parameters[5], List.of());
            Platform.INSTANCE.copyClimateSeed(world, sampler);
            this.biomes = new BiomeLookup(source, climate, sampler, index);
        }

        boolean agrees(Noises other, int x, int y, int z) {
            if (!density.agrees(other.density, x, y, z) || !realDensity.agrees(other.realDensity, x, y, z)) {
                return false;
            }
            for (int i = 0; i < climate.length; i++) {
                if (!climate[i].agrees(other.climate[i], x, y, z)) {
                    return false;
                }
            }
            double interpolated = (x + y) % 3 * 0.4;
            return finalDensity == null
                    || finalDensity.at(interpolated, x, y, z) == other.finalDensity.at(interpolated, x, y, z);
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
        return noises.get().realDensity.at(x, y, z);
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
        return noises.get().biomes.at(quartX, quartY, quartZ);
    }

    /** Biome at the given block, sampled the way chunk generation does. */
    public Holder<Biome> biome(int x, int y, int z) {
        return noiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
    }
}
