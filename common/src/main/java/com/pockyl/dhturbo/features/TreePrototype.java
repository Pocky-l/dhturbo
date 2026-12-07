package com.pockyl.dhturbo.features;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Volumetric multi-resolution tree prototype captured from real feature/Branched execution.
 */
public record TreePrototype(
        TreePrototypeKey key,
        int variantIndex,
        int trunkHeight,
        int canopyRadius,
        int canopyMinYOffset,
        int canopyMaxYOffset,
        float canopyDensity,
        BlockState logState,
        BlockState leafState
) {
}
