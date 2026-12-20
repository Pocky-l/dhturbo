package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.pockyl.dhturbo.surface.VirtualLevels;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A feature that throws on the virtual level is caught at each of its tries, not by whoever called it: mods that wrap
 * the feature's call (Structure Essentials logs every failure, millions of lines over a horizon) never see it, and a
 * patch whose flower fails goes on with its other tries. On a virtual level the placement runs here (vanilla's loop,
 * without its debug counter), so a wrapper of the call inside {@link FeaturePlacer} is never reached. Real levels pass
 * straight through.
 */
@Mixin(FeaturePlacer.class)
public abstract class PlacedFeatureMixin {
    @Shadow
    @Final
    private WorldGenLevel level;
    @Shadow
    @Final
    private ChunkGenerator generator;

    @WrapMethod(method = "place(Lnet/minecraft/world/level/levelgen/placement/PlacedFeature;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Z)Z")
    private boolean dhturbo$catchOnVirtualLevel(PlacedFeature placed, RandomSource random, BlockPos origin, boolean biomeCheck,
                                                 Operation<Boolean> original) {
        if (!VirtualLevels.is(level)) {
            return original.call(placed, random, origin, biomeCheck);
        }
        Feature feature = placed.feature().value();
        List<PlacementModifier> placement = placed.placement();
        if (placement.isEmpty()) {
            return VirtualLevels.placeFeature(level, placed, () -> feature.place(level, generator, random, origin));
        }
        PlacementContext context = new PlacementContext(level, generator, biomeCheck ? Optional.of(placed) : Optional.empty());
        List<BlockPos> positions = new ArrayList<>();
        List<Integer> modifierIndices = new ArrayList<>();
        List<BlockPos> modified = new ArrayList<>();
        positions.add(origin);
        modifierIndices.add(0);
        boolean placedAny = false;
        while (!positions.isEmpty()) {
            BlockPos pos = positions.removeLast();
            int modifierIndex = modifierIndices.removeLast();
            modified.clear();
            placement.get(modifierIndex).modify(context, random, pos, modified::add);
            int next = modifierIndex + 1;
            if (next < placement.size()) {
                for (int i = modified.size() - 1; i >= 0; i--) {
                    positions.add(modified.get(i));
                    modifierIndices.add(next);
                }
            } else {
                for (BlockPos at : modified) {
                    placedAny |= VirtualLevels.placeFeature(level, placed, () -> feature.place(level, generator, random, at));
                }
            }
        }
        return placedAny;
    }
}
