package com.pockyl.dhturbo.mixin;

import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The heightmap a modifier puts positions on. */
@Mixin(HeightmapPlacement.class)
public interface HeightmapPlacementAccessor {
    @Accessor("heightmap")
    Heightmap.Types dhturbo$heightmap();
}
