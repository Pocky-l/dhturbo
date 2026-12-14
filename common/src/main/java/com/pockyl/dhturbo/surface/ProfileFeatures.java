package com.pockyl.dhturbo.surface;

import com.pockyl.dhturbo.features.DeterministicFeatureReplay;
import com.pockyl.dhturbo.features.FeatureGraphScanner;
import com.pockyl.dhturbo.terrain.TerrainBackend;
import java.util.stream.IntStream;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import com.pockyl.dhturbo.DhTurbo;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * What grows and stands on the terrain of worlds without a single surface: chorus and small islands in the End, huge
 * fungi, vines, basalt and glowstone in the Nether. The game's own features run with its own seeds on a {@link VirtualLevel}
 * over the full profile of each column, like {@link RealTrees} does on a height field. Blocks of the terrain are worked out
 * only where a feature asks, since a chunk touches a few columns and a tile holds hundreds of chunks.
 */
public final class ProfileFeatures {
    /** Columns at most this wide get the features; farther away they are lost in a single column anyway. */
    private static final int MAX_SPACING = 4;
    /** Under a ceiling features are denser and only seen from close by: a tile took 3.7 s with 4-block columns. */
    private static final int MAX_SPACING_UNDER_CEILING = 2;
    /** Chunks this far from a tile are replayed: a feature reaches into the chunks around its own. */
    private static final int CHUNK_REACH = 16;
    private final List<GenerationStep.Decoration> stepsUsed = new ArrayList<>();
    private final TerrainBackend backend;
    private final int[] elevations;
    /** Inside the rock or too small to see. */
    private static final Set<Feature<?>> HIDDEN = Set.of(Feature.ORE, Feature.SCATTERED_ORE, Feature.SPRING, Feature.REPLACE_BLOBS);
    private static final Map<String, Boolean> REPORTED = new ConcurrentHashMap<>();
    /** Developer switch {@code -Ddhturbo.featureTimes=true}: time spent per placed feature, for {@link #timesReport}. */
    private static final boolean TIMED = Boolean.getBoolean(DhTurbo.MOD_ID + ".featureTimes");
    private static final Map<String, LongAdder> TIMES = new ConcurrentHashMap<>();

    private final NoiseBasedChunkGenerator generator;
    private final SurfaceSampler sampler;
    private final ProfileTerrain profile;
    @Nullable
    private final VanillaSurface surface;
    private final long seed;
    private final RegistryAccess registries;
    private final DimensionType dimensionType;
    private final int minY;
    private final int height;
    private final int seaLevel;
    /** Per step of {@link #stepsUsed}: the features of the step in vanilla's order, and per biome the ones replayed. */
    private final List<List<PlacedFeature>> stepFeatures = new ArrayList<>();
    private final List<Map<Holder<Biome>, int[]>> biomeFeatures = new ArrayList<>();
    private final LongAdder failures = new LongAdder();

    ProfileFeatures(NoiseBasedChunkGenerator generator, SurfaceSampler sampler, ProfileTerrain profile, @Nullable VanillaSurface surface,
                    long seed, RegistryAccess registries, DimensionType dimensionType) {
        this.generator = generator;
        this.sampler = sampler;
        this.profile = profile;
        this.surface = surface;
        this.seed = seed;
        this.registries = registries;
        this.dimensionType = dimensionType;
        this.minY = sampler.minY();
        this.height = sampler.maxY() - sampler.minY();
        this.seaLevel = sampler.seaLevel();
        this.backend = sampler.asBackend();
        // Keep the original centre, plus likely island and cavern floors. Never sample outside the profile.
        this.elevations = (generator.getBiomeSource().getClass() == net.minecraft.world.level.biome.TheEndBiomeSource.class
                || generator.getBiomeSource().getClass() == net.minecraft.world.level.biome.MultiNoiseBiomeSource.class)
                && generator.getBiomeSource().possibleBiomes().stream().allMatch(b -> b.unwrapKey()
                        .map(k -> k.location().getNamespace().equals("minecraft")).orElse(false))
                ? new int[]{minY + height / 2}
                : IntStream.of(minY + height / 2,
                Math.max(minY, seaLevel), minY + height / 4, minY + height * 3 / 4)
                .filter(y -> y < minY + height).distinct().toArray();
        // Same call as ChunkGenerator's own, so feature indices (and seeds) are identical.
        List<FeatureSorter.StepFeatureData> perStep = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                biome -> generator.getBiomeGenerationSettings(biome).features(), true);
        for (GenerationStep.Decoration step : GenerationStep.Decoration.values()) {
            boolean regular = step == GenerationStep.Decoration.RAW_GENERATION
                    || step == GenerationStep.Decoration.SURFACE_STRUCTURES
                    || step == GenerationStep.Decoration.UNDERGROUND_DECORATION
                    || step == GenerationStep.Decoration.VEGETAL_DECORATION;
            if (!regular && step != GenerationStep.Decoration.LOCAL_MODIFICATIONS
                    && step != GenerationStep.Decoration.TOP_LAYER_MODIFICATION) continue;
            int ordinal = step.ordinal();
            List<PlacedFeature> features = ordinal < perStep.size() ? perStep.get(ordinal).features() : List.of();
            Object2IntMap<PlacedFeature> indices = new Object2IntOpenHashMap<>();
            for (int i = 0; i < features.size(); i++) {
                PlacedFeature placed = features.get(i);
                if (visible(placed) && (regular || FeatureGraphScanner.canopyCandidate(placed))) {
                    indices.put(placed, i);
                }
            }
            Map<Holder<Biome>, int[]> perBiome = new HashMap<>();
            for (Holder<Biome> biome : generator.getBiomeSource().possibleBiomes()) {
                List<HolderSet<PlacedFeature>> steps = generator.getBiomeGenerationSettings(biome).features();
                if (ordinal >= steps.size()) {
                    continue;
                }
                Set<Integer> chosen = new HashSet<>();
                steps.get(ordinal).forEach(holder -> {
                    if (indices.containsKey(holder.value())) {
                        chosen.add(indices.getInt(holder.value()));
                    }
                });
                perBiome.put(biome, chosen.stream().mapToInt(Integer::intValue).sorted().toArray());
            }
            if (indices.isEmpty()) continue;
            stepsUsed.add(step);
            stepFeatures.add(features);
            biomeFeatures.add(perBiome);
        }
    }

    private String name(PlacedFeature feature) {
        return String.valueOf(registries.registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE).getKey(feature));
    }

    /** The placed features that took the most time since the start, with {@code -Ddhturbo.featureTimes=true}; empty otherwise. */
    public static String timesReport() {
        long total = TIMES.values().stream().mapToLong(LongAdder::sum).sum();
        if (total == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "features %.0f s:", total / 1e9));
        TIMES.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum())).limit(15)
                .forEach(e -> out.append(String.format(java.util.Locale.ROOT, " %s %.0f%%;", e.getKey(), 100.0 * e.getValue().sum() / total)));
        return out.toString();
    }

    private static boolean visible(PlacedFeature feature) {
        return feature.getFeatures().noneMatch(configured -> HIDDEN.contains(configured.feature()) || fire(configured));
    }

    /**
     * A patch of fire (the Nether's {@code patch_fire}, {@code patch_soul_fire}): single flames, too small to see at a distance,
     * yet a fifth to two fifths of a Nether tile's feature time (GH #13).
     */
    private static boolean fire(net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?> configured) {
        // A random patch does not list the feature it scatters among its own.
        if (configured.config() instanceof net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration patch) {
            return patch.feature().value().getFeatures().anyMatch(ProfileFeatures::fire);
        }
        if (configured.config() instanceof net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration block
                && block.toPlace() instanceof net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider only) {
            return only.getState(net.minecraft.util.RandomSource.create(0L), BlockPos.ZERO).getBlock()
                    instanceof net.minecraft.world.level.block.BaseFireBlock;
        }
        return false;
    }

    /** Whether tiles with columns this wide get the features. */
    boolean reaches(int spacing) {
        return spacing <= (dimensionType.hasCeiling() ? MAX_SPACING_UNDER_CEILING : MAX_SPACING);
    }

    /** Features that failed on the virtual level since the last call. */
    long takeFailures() {
        return failures.sumThenReset();
    }

    /** What the features put into each column of a tile, or null where they left it alone. */
    RealStructures.Column[] plant(int minX, int minZ, int spacing, int width) {
        int size = width * spacing;
        int fromChunkX = (minX - CHUNK_REACH) >> 4;
        int fromChunkZ = (minZ - CHUNK_REACH) >> 4;
        int toChunkX = (minX + size + CHUNK_REACH - 1) >> 4;
        int toChunkZ = (minZ + size + CHUNK_REACH - 1) >> 4;
        // Features reach into the chunks around their own: rows share what they work out about the terrain.
        Profiles profiles = new Profiles((fromChunkX << 4) - CHUNK_REACH, (fromChunkZ << 4) - CHUNK_REACH,
                (toChunkX - fromChunkX + 1 << 4) + 2 * CHUNK_REACH);
        List<VirtualLevel> rows = new ArrayList<>();
        List<Runnable> tasks = new ArrayList<>();
        for (int chunkZ = fromChunkZ; chunkZ <= toChunkZ; chunkZ++) {
            Ground ground = new Ground(profiles);
            VirtualLevel level = new VirtualLevel(ground, seed, minY, height, seaLevel, registries, dimensionType);
            rows.add(level);
            int row = chunkZ;
            tasks.add(() -> {
                WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0));
                // Three rolling X slices per row. Adjacent chunks share six of their nine centres.
                @SuppressWarnings("unchecked")
                Holder<Biome>[] window = new Holder[9 * elevations.length];
                BitSet selected = new BitSet();
                for (int chunkX = fromChunkX; chunkX <= toChunkX; chunkX++) {
                    for (int cx = chunkX == fromChunkX ? chunkX - 1 : chunkX + 1; cx <= chunkX + 1; cx++) {
                        int cursor = Math.floorMod(cx, 3) * 3 * elevations.length;
                        for (int cz = row - 1; cz <= row + 1; cz++) {
                            for (int y : elevations) {
                                window[cursor++] = backend.sampleBiome(cx * 16 + 8, y, cz * 16 + 8);
                            }
                        }
                    }
                    decorate(level, window, selected, random, chunkX << 4, row << 4);
                }
            });
        }
        SurfaceTile.run(tasks);
        ColumnStacks placed = new ColumnStacks(width * width);
        for (VirtualLevel level : rows) {
            failures.add(level.failures());
            level.placed().forEach(minX, minZ, minX + size - 1, minZ + size - 1, (x, y, z, state) -> {
                int i = (x - minX) / spacing;
                int j = (z - minZ) / spacing;
                int rank = x - minX - i * spacing + (z - minZ - j * spacing) * spacing;
                // Distant Horizons merges real columns slice by slice and only air loses, so a wide column holds a block
                // wherever any column under it does; what a feature cleared stays with the corner, like the ground.
                if (rank == 0 || !state.isAir()) {
                    placed.put(i + j * width, y, rank, state);
                }
            });
        }
        RealStructures.Column[] columns = new RealStructures.Column[width * width];
        for (int i = 0; i < columns.length; i++) {
            if (placed.get(i) != null) {
                columns[i] = column(placed.get(i));
            }
        }
        return columns;
    }

    /** Runs of one block; the top stays unset, nothing on these columns gets snow. */
    private RealStructures.Column column(ColumnStacks.Stack stack) {
        BlockState[] blocks = stack.blocks();
        int runs = 0;
        for (int n = 0; n < blocks.length; n++) {
            if (blocks[n] != null && (n == 0 || blocks[n] != blocks[n - 1])) {
                runs++;
            }
        }
        int[] bottoms = new int[runs];
        int[] tops = new int[runs];
        BlockState[] states = new BlockState[runs];
        int run = -1;
        for (int n = 0; n < blocks.length; n++) {
            if (blocks[n] == null) {
                continue;
            }
            int y = stack.bottom() + n;
            if (n == 0 || blocks[n] != blocks[n - 1]) {
                run++;
                bottoms[run] = y;
                states[run] = blocks[n];
            }
            tops[run] = y + 1;
        }
        return new RealStructures.Column(bottoms, tops, states, minY);
    }

    private void decorate(VirtualLevel level, Holder<Biome>[] window, BitSet selected,
                          WorldgenRandom random, int blockX, int blockZ) {
        long decorationSeed = random.setDecorationSeed(seed, blockX, blockZ);
        BlockPos origin = new BlockPos(blockX, minY, blockZ);
        for (int s = 0; s < stepsUsed.size(); s++) {
            Map<Holder<Biome>, int[]> perBiome = biomeFeatures.get(s);
            selected.clear();
            Holder<Biome> previous = null;
            for (Holder<Biome> biome : window) {
                if (biome == previous) continue;
                previous = biome;
                int[] indices = perBiome.get(biome);
                if (indices != null) for (int index : indices) selected.set(index);
            }
            for (int index = selected.nextSetBit(0); index >= 0; index = selected.nextSetBit(index + 1)) {
                DeterministicFeatureReplay.seedFeature(random, decorationSeed, index, stepsUsed.get(s).ordinal());
                PlacedFeature feature = stepFeatures.get(s).get(index);
                long start = TIMED ? System.nanoTime() : 0L;
                try {
                    feature.placeWithBiomeCheck(level.view, (ChunkGenerator) generator, random, origin);
                } catch (VirtualLevel.NoEntities e) {
                    // End crystals on the spikes: the blocks are placed by then.
                } catch (RuntimeException e) {
                    failures.increment();
                    String key = feature + ": " + e;
                    if (REPORTED.size() < 20 && REPORTED.putIfAbsent(key, Boolean.TRUE) == null) {
                        DhTurbo.LOGGER.info("Feature failed on the virtual level and is skipped there: {}", key, e);
                    }
                } finally {
                    if (TIMED) {
                        TIMES.computeIfAbsent(name(feature), k -> new LongAdder()).add(System.nanoTime() - start);
                    }
                }
            }
        }
    }

    /** What is known about one column: where it is solid and, block by block as they are asked for, what it is made of. */
    private static final class Profile {
        private final boolean[] solid;
        /** First open Y above the highest solid block of the column, or the bottom of the world. */
        private final int top;
        /** Two rows may fill in the same block at once; they come to the same answer. */
        private final BlockState[] ruled;

        Profile(boolean[] solid, int minY) {
            this.solid = solid;
            this.ruled = new BlockState[solid.length];
            int highest = solid.length - 1;
            while (highest >= 0 && !solid[highest]) {
                highest--;
            }
            this.top = minY + highest + 1;
        }
    }

    /**
     * The columns of the area features are replayed on, worked out as they are asked for and shared by all rows. Without
     * locks: at worst two rows work out the same column.
     */
    private final class Profiles {
        private final int minX;
        private final int minZ;
        private final int size;
        private final Profile[] columns;
        private final int cell = sampler.cellWidth();
        private final int cornerMinX;
        private final int cornerMinZ;
        private final int cornerSize;
        private final double[][] corners;

        Profiles(int minX, int minZ, int size) {
            this.minX = minX;
            this.minZ = minZ;
            this.size = size;
            this.columns = new Profile[size * size];
            this.cornerMinX = Math.floorDiv(minX, cell);
            this.cornerMinZ = Math.floorDiv(minZ, cell);
            this.cornerSize = size / cell + 3;
            this.corners = new double[cornerSize * cornerSize][];
        }

        Profile at(int x, int z) {
            int i = x - minX;
            int j = z - minZ;
            if (i < 0 || j < 0 || i >= size || j >= size) {
                // Hardly ever: nothing vanilla places reaches that far.
                return make(x, z);
            }
            Profile known = columns[i + j * size];
            if (known == null) {
                known = make(x, z);
                columns[i + j * size] = known;
            }
            return known;
        }

        private Profile make(int x, int z) {
            int cellX = Math.floorDiv(x, cell);
            int cellZ = Math.floorDiv(z, cell);
            return new Profile(profile.column(x, z, corner(cellX, cellZ), corner(cellX + 1, cellZ), corner(cellX, cellZ + 1),
                    corner(cellX + 1, cellZ + 1), (double) (x - cellX * cell) / cell, (double) (z - cellZ * cell) / cell), minY);
        }

        private double[] corner(int cellX, int cellZ) {
            int i = cellX - cornerMinX;
            int j = cellZ - cornerMinZ;
            if (i < 0 || j < 0 || i >= cornerSize || j >= cornerSize) {
                return profile.corner(cellX * cell, cellZ * cell);
            }
            double[] known = corners[i + j * cornerSize];
            if (known == null) {
                known = profile.corner(cellX * cell, cellZ * cell);
                corners[i + j * cornerSize] = known;
            }
            return known;
        }
    }

    /** The terrain as features see it, for one row of chunks on one thread. */
    private final class Ground implements VirtualLevel.Terrain {
        private final Profiles profiles;
        private final BlockState rock = generator.generatorSettings().value().defaultBlock();
        private final BlockState fluid = generator.generatorSettings().value().defaultFluid();
        /** The surface rules, taken by the thread the row runs on. */
        private VanillaSurface.Pass rules;
        private Profile last;
        private int lastX;
        private int lastZ;

        Ground(Profiles profiles) {
            this.profiles = profiles;
        }

        private Profile at(int x, int z) {
            if (last == null || x != lastX || z != lastZ) {
                last = profiles.at(x, z);
                lastX = x;
                lastZ = z;
            }
            return last;
        }

        @Override
        public int ground(int x, int z) {
            return at(x, z).top;
        }

        @Override
        public BlockState top(int x, int z) {
            return rock;
        }

        @Override
        public Holder<Biome> biome(int x, int y, int z) {
            return sampler.biome(x, y, z);
        }

        @Override
        public Boolean solid(int x, int y, int z) {
            return rockAt(x, y, z);
        }

        @Override
        public boolean rockAt(int x, int y, int z) {
            return y >= minY && y < minY + height && at(x, z).solid[y - minY];
        }

        @Override
        public BlockState rock() {
            return rock;
        }

        @Override
        public BlockState fluid() {
            return fluid;
        }

        /** The block after the surface rules: fungi only grow on nylium, chorus on end stone. */
        @Override
        @Nullable
        public BlockState block(int x, int y, int z) {
            if (surface == null || y < minY || y >= minY + height) {
                return null;
            }
            Profile column = at(x, z);
            if (!column.solid[y - minY]) {
                return VanillaSurface.open(y, seaLevel, fluid);
            }
            BlockState known = column.ruled[y - minY];
            if (known == null) {
                if (rules == null) {
                    rules = surface.pass(x, z, (a, b) -> sampler.maxY(), false);
                }
                known = rules.profileBlock(x, z, column.solid, y);
                column.ruled[y - minY] = known;
            }
            return known;
        }
    }
}
