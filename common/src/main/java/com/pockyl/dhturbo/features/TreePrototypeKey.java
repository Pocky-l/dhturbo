package com.pockyl.dhturbo.features;

import net.minecraft.resources.ResourceLocation;

/**
 * Key for contextualized tree prototypes in {@link TreePrototypeAtlas}.
 */
public record TreePrototypeKey(
        ResourceLocation featureId,
        ResourceLocation biomeId,
        SlopeBucket slopeBucket,
        boolean nearWater
) {
    public enum SlopeBucket {
        FLAT,
        SLOPED,
        STEEP
    }

    public static SlopeBucket bucketForSlope(int deltaHeight) {
        if (deltaHeight <= 1) return SlopeBucket.FLAT;
        if (deltaHeight <= 3) return SlopeBucket.SLOPED;
        return SlopeBucket.STEEP;
    }
}
