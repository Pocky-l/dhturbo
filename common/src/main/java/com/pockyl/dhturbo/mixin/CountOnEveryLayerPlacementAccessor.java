package com.pockyl.dhturbo.mixin;

import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How often a modifier tries on each floor of the Nether. */
@Mixin(CountOnEveryLayerPlacement.class)
public interface CountOnEveryLayerPlacementAccessor {
    @Accessor("count")
    IntProvider dhturbo$count();
}
