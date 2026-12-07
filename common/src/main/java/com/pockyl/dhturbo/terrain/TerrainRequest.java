package com.pockyl.dhturbo.terrain;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Immutable terrain sampling request covering a 2D tile grid at variable resolution.
 */
public record TerrainRequest(
        ResourceKey<Level> dimension,
        long seed,
        int minX,
        int minZ,
        int spacing,
        int width,
        int height,
        boolean includeMultipleSurfaces,
        boolean preserveExposedCaves
) {
    public int columnCount() {
        return width * height;
    }

    public int index(int gx, int gz) {
        return gz * width + gx;
    }
}
