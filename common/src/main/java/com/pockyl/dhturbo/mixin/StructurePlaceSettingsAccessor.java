package com.pockyl.dhturbo.mixin;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(StructurePlaceSettings.class)
public interface StructurePlaceSettingsAccessor {
    /** The random given to the settings; without one every position has its own. */
    @Nullable
    @Accessor("random")
    RandomSource dhturbo$random();
}
