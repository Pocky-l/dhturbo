package com.pockyl.dhturbo.surface;

import net.minecraft.core.QuartPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Checks that this mod reads a level's terrain right before it draws it: the terrain it computes is compared with what
 * the level's own generator answers on a few dozen columns spread over the world. Terrain mods can shape the world in
 * ways the noise settings do not show (their own chunk generator, state attached to the level's random state, mixins
 * into chunk generation); then the heights disagree and the level is better left to Distant Horizons' own generator
 * than drawn wrong.
 */
public final class TerrainCheck {
    /** Columns compared, spread over this many blocks around the world's centre. */
    private static final int COLUMNS = 32;
    private static final int RANGE = 12_000;
    /**
     * Blocks a height may be off and still agree: the real generator's heights include caves that open at the surface,
     * and terrain mods may smooth their terrain in ways a column alone does not show.
     */
    private static final int HEIGHT_TOLERANCE = 6;
    /** Share of columns (heights) or blocks (profiles) that must agree. Vanilla and data-pack worlds agree on 95%+. */
    private static final double REQUIRED = 0.75;
    /** Profiled worlds: every this many blocks of a column are compared. */
    private static final int PROFILE_STEP = 4;
    private static final int PROFILE_COLUMNS = 12;
    /** More values than any level has at the checked places: a limit for what a client reads from the network. */
    private static final int MAX_VALUES = 65_536;
    /** {@code fillFromNoise}, also by the names the game runs with outside development: Forge 1.20.1's and Fabric's. */
    private static final Set<String> FILL_METHODS = Set.of("fillFromNoise", "m_213974_", "method_12088");

    private TerrainCheck() {
    }

    /** Outcome of a check; {@code reason} says in a few words why a level cannot be drawn, or is null. */
    public record Result(int agreeing, int compared, @Nullable String reason) {
        public boolean passed() {
            return reason == null;
        }

        static Result of(int agreeing, int compared, String what) {
            boolean passed = compared > 0 && agreeing >= compared * REQUIRED;
            return new Result(agreeing, compared, passed ? null : String.format(Locale.ROOT,
                    "its terrain does not come out of its noise settings as expected (%s agree on %d of %d)",
                    what, agreeing, compared));
        }
    }

    /**
     * Why a level's chunk generator cannot be read at all, or null when it is a noise generator this mod understands:
     * another kind of generator, or a noise generator subclass that fills chunks its own way.
     */
    @Nullable
    public static String unreadable(ChunkGenerator generator) {
        if (!(generator instanceof NoiseBasedChunkGenerator)) {
            return "it uses its own chunk generator (" + generator.getClass().getName() + ")";
        }
        for (Class<?> type = generator.getClass(); type != NoiseBasedChunkGenerator.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (FILL_METHODS.contains(method.getName())) {
                    return "its chunk generator fills chunks its own way (" + generator.getClass().getName() + ")";
                }
            }
        }
        return null;
    }

    /**
     * Compares the terrain of {@code builder} with the real generator's.
     *
     * @param real      the level's generator
     * @param realState the level's random state, as chunk generation uses it
     */
    public static Result run(ColumnBuilder builder, ChunkGenerator real, RandomState realState, LevelHeightAccessor heights,
                             long seed) {
        return run(builder.sampler(), builder.profile(), real, realState, heights, seed);
    }

    public static Result run(SurfaceSampler sampler, @Nullable ProfileTerrain profile, ChunkGenerator real,
                             RandomState realState, LevelHeightAccessor heights, long seed) {
        return compare(sampler, profile, reference(sampler.minY(), sampler.maxY(), profile != null, real, realState, heights,
                seed), seed);
    }

    /**
     * What a level's own generator answers at the checked places, small enough to send to a client: ground heights, or
     * for worlds without a single surface 1 and 0 for solid and open blocks; and the biome of every checked column.
     */
    public record Reference(boolean profiled, List<Integer> terrain, List<String> biomes) {
        public void write(FriendlyByteBuf buffer) {
            buffer.writeBoolean(profiled);
            buffer.writeCollection(terrain, FriendlyByteBuf::writeVarInt);
            buffer.writeCollection(biomes, FriendlyByteBuf::writeUtf);
        }

        public static Reference read(FriendlyByteBuf buffer) {
            return new Reference(buffer.readBoolean(),
                    buffer.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_VALUES), FriendlyByteBuf::readVarInt),
                    buffer.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, MAX_VALUES), FriendlyByteBuf::readUtf));
        }
    }

    /** Asks the level's generator at the checked places; {@code minY} and {@code maxY} are those of its noise. */
    public static Reference reference(int minY, int maxY, boolean profiled, ChunkGenerator real, RandomState realState,
                                      LevelHeightAccessor heights, long seed) {
        Random random = random(seed);
        List<Integer> terrain = new ArrayList<>();
        List<String> biomes = new ArrayList<>();
        for (int i = 0; i < (profiled ? PROFILE_COLUMNS : COLUMNS); i++) {
            int x = random.nextInt(2 * RANGE) - RANGE;
            int z = random.nextInt(2 * RANGE) - RANGE;
            int biomeY = real.getSeaLevel();
            if (profiled) {
                NoiseColumn column = real.getBaseColumn(x, z, heights, realState);
                for (int y = minY; y < maxY; y += PROFILE_STEP) {
                    BlockState state = column.getBlock(y);
                    terrain.add(!state.isAir() && state.getFluidState().isEmpty() ? 1 : 0);
                }
            } else {
                int height = real.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, realState);
                terrain.add(height);
                biomeY = Math.max(biomeY, height);
            }
            biomes.add(real.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(biomeY),
                    QuartPos.fromBlock(z), realState.sampler()).unwrapKey().map(key -> key.location().toString()).orElse(""));
        }
        return new Reference(profiled, terrain, biomes);
    }

    /** Compares our terrain with the generator's answers for the same seed. */
    public static Result compare(SurfaceSampler sampler, @Nullable ProfileTerrain profile, Reference reference, long seed) {
        if (reference.profiled() != (profile != null)) {
            return Result.of(0, 1, "kinds of terrain");
        }
        Random random = random(seed);
        ProfileTerrain.Columns ours = profile != null ? profile.columns() : null;
        int agreeing = 0;
        int compared = 0;
        int sameBiomes = 0;
        for (int i = 0; i < reference.biomes().size(); i++) {
            int x = random.nextInt(2 * RANGE) - RANGE;
            int z = random.nextInt(2 * RANGE) - RANGE;
            int biomeY = sampler.seaLevel();
            if (ours != null) {
                for (int y = profile.minY(); y < profile.minY() + profile.height(); y += PROFILE_STEP) {
                    if (compared < reference.terrain().size() && (reference.terrain().get(compared) == 1) == ours.solid(x, y, z)) {
                        agreeing++;
                    }
                    compared++;
                }
            } else {
                int theirs = i < reference.terrain().size() ? reference.terrain().get(i) : Integer.MIN_VALUE / 2;
                if (Math.abs(sampler.surfaceHeight(x, z, sampler.seaLevel()) - theirs) <= HEIGHT_TOLERANCE) {
                    agreeing++;
                }
                biomeY = Math.max(biomeY, theirs);
                compared++;
            }
            String biome = sampler.biome(x, biomeY, z).unwrapKey().map(key -> key.location().toString()).orElse("");
            if (biome.equals(reference.biomes().get(i))) {
                sameBiomes++;
            }
        }
        Result terrain = Result.of(agreeing, compared, ours != null ? "blocks" : "heights");
        Result biomes = Result.of(sameBiomes, reference.biomes().size(), "biomes");
        return terrain.passed() && !biomes.passed() ? biomes : terrain;
    }

    private static Random random(long seed) {
        return new Random(seed ^ 0x7E44A1CL);
    }
}
