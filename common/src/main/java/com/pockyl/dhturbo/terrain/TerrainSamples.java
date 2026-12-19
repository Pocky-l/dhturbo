package com.pockyl.dhturbo.terrain;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

/**
 * Sampled terrain heights, optional secondary overhang/cave surfaces, and biomes for a {@link TerrainRequest}.
 */
public final class TerrainSamples {
    public static final int NO_SECONDARY_SURFACE = Integer.MIN_VALUE;

    private final int minX;
    private final int minZ;
    private final int spacing;
    private final int width;
    private final int height;
    private final int[] topHeights;
    private final int[] secondarySurfaces;
    private final Holder<Biome>[] biomes;
    private final boolean[] adaptiveSubdivided;
    private final boolean fromGpu;

    public TerrainSamples(
            int minX,
            int minZ,
            int spacing,
            int width,
            int height,
            int[] topHeights,
            int[] secondarySurfaces,
            Holder<Biome>[] biomes,
            boolean[] adaptiveSubdivided,
            boolean fromGpu
    ) {
        this.minX = minX;
        this.minZ = minZ;
        this.spacing = spacing;
        this.width = width;
        this.height = height;
        this.topHeights = topHeights;
        this.secondarySurfaces = secondarySurfaces;
        this.biomes = biomes;
        this.adaptiveSubdivided = adaptiveSubdivided;
        this.fromGpu = fromGpu;
    }

    public int minX() { return minX; }
    public int minZ() { return minZ; }
    public int spacing() { return spacing; }
    public int width() { return width; }
    public int height() { return height; }
    public boolean fromGpu() { return fromGpu; }

    public int topHeightAt(int gx, int gz) {
        return topHeights[gz * width + gx];
    }

    public int secondarySurfaceAt(int gx, int gz) {
        if (secondarySurfaces == null) {
            return NO_SECONDARY_SURFACE;
        }
        return secondarySurfaces[gz * width + gx];
    }

    public Holder<Biome> biomeAt(int gx, int gz) {
        return biomes[gz * width + gx];
    }

    public boolean wasSubdivided(int gx, int gz) {
        return adaptiveSubdivided != null && adaptiveSubdivided[gz * width + gx];
    }

    public int[] rawTopHeights() { return topHeights; }
    public int[] rawSecondarySurfaces() { return secondarySurfaces; }
    public Holder<Biome>[] rawBiomes() { return biomes; }
}
