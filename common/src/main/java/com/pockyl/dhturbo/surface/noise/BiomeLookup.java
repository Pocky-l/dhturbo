package com.pockyl.dhturbo.surface.noise;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Random;

/**
 * One thread's biomes of a world. Asked for by the terrain, the surface rules, structures and trees, mostly at the same
 * places: the last few thousand answers are kept. New ones come from the compiled climate and the flat
 * {@link BiomeIndex} when the source is vanilla's multi-noise one, untouched by mods; any other source is asked itself.
 */
public final class BiomeLookup {
    private static final int BITS = 12;
    private static final int CHECKS = 512;

    private final BiomeSource source;
    /** Temperature, humidity, continentalness, erosion, depth, weirdness: the order of vanilla's climate points. */
    private final Node[] climate;
    private final Climate.Sampler sampler;
    @Nullable
    private final BiomeIndex.Search<Holder<Biome>> search;
    private final boolean remember;
    private final long[] keys = new long[1 << BITS];
    /** By entry, the search's result. */
    private final int[] leaves = new int[1 << BITS];
    @SuppressWarnings("unchecked")
    private final Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder[1 << BITS];

    /** @param index see {@link #index}; null to ask the source */
    public BiomeLookup(BiomeSource source, Node[] climate, Climate.Sampler sampler,
                       @Nullable BiomeIndex<Holder<Biome>> index) {
        this.source = source;
        this.climate = climate;
        this.sampler = sampler;
        this.search = index == null ? null : index.search();
        // Vanilla's sources are pure functions of the climate and the place; a mod's own may be anything.
        this.remember = source.getClass().getName().startsWith("net.minecraft.");
    }

    /** The flat index of a source whose answers it can give, null for all others. */
    @Nullable
    public static BiomeIndex<Holder<Biome>> index(BiomeSource source) {
        if (source.getClass() != MultiNoiseBiomeSource.class || changed(BiomeSource.class)
                || changed(MultiNoiseBiomeSource.class) || changed(Climate.ParameterList.class)
                || changed(Climate.RTree.class)) {
            return null;
        }
        return BiomeIndex.of(((MultiNoiseBiomeSource) source).parameters());
    }

    /** Whether a mod's mixin added an interface or an injected method (their names carry a {@code $}). */
    private static boolean changed(Class<?> type) {
        if (type != BiomeSource.class && type.getInterfaces().length > 0) {
            return true;
        }
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().contains("$") && !method.getName().startsWith("lambda$")) {
                return true;
            }
        }
        return false;
    }

    /** Whether the index gives the source's own answers, on sample points all over the world. */
    public boolean matchesSource(int minY, int height) {
        if (search == null) {
            return false;
        }
        Random random = new Random(3);
        for (int i = 0; i < CHECKS; i++) {
            int reach = i % 2 == 0 ? 10_000 : 5_000_000;
            int quartX = random.nextInt(2 * reach) - reach;
            int quartZ = random.nextInt(2 * reach) - reach;
            int quartY = minY + random.nextInt(height) >> 2;
            Holder<Biome> expected = source.getNoiseBiome(quartX, quartY, quartZ, sampler);
            if (find(quartX, quartY, quartZ) != expected && !search.tied(expected)) {
                return false;
            }
        }
        return true;
    }

    private Holder<Biome> find(int quartX, int quartY, int quartZ) {
        if (search == null) {
            return source.getNoiseBiome(quartX, quartY, quartZ, sampler);
        }
        int x = quartX << 2;
        int y = quartY << 2;
        int z = quartZ << 2;
        return search.find(BiomeIndex.quantize(climate[0].at(x, y, z)), BiomeIndex.quantize(climate[1].at(x, y, z)),
                BiomeIndex.quantize(climate[2].at(x, y, z)), BiomeIndex.quantize(climate[3].at(x, y, z)),
                BiomeIndex.quantize(climate[4].at(x, y, z)), BiomeIndex.quantize(climate[5].at(x, y, z)));
    }

    public Holder<Biome> at(int quartX, int quartY, int quartZ) {
        if (!remember) {
            return find(quartX, quartY, quartZ);
        }
        long key = (quartX & 0xFFFFFFL) << 40 | (quartZ & 0xFFFFFFL) << 16 | quartY & 0xFFFFL;
        int index = (int) (key * 0x9E3779B97F4A7C15L >>> 64 - BITS);
        Holder<Biome> biome = biomes[index];
        if (biome != null && keys[index] == key) {
            if (search != null) {
                search.startFrom(leaves[index]);
            }
            return biome;
        }
        biome = find(quartX, quartY, quartZ);
        if (search != null) {
            if (search.ambiguous()) {
                // The next answer depends on where the search comes from.
                return biome;
            }
            leaves[index] = search.last();
        }
        keys[index] = key;
        biomes[index] = biome;
        return biome;
    }
}
