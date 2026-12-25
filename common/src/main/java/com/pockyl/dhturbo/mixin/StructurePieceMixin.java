package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.pockyl.dhturbo.surface.StructureBoxes;
import com.pockyl.dhturbo.surface.VirtualLevels;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Box fills of distant structures walk the chunk's share of the box only (see {@link StructureBoxes}). */
@Mixin(StructurePiece.class)
public abstract class StructurePieceMixin {
    @Shadow
    protected abstract int getWorldX(int x, int z);

    @Shadow
    protected abstract int getWorldY(int y);

    @Shadow
    protected abstract int getWorldZ(int x, int z);

    @Shadow
    protected abstract void placeBlock(WorldGenLevel level, BlockState state, int x, int y, int z, BoundingBox box);

    @WrapMethod(method = "generateBox(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;IIIIIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Z)V")
    private void dhturbo$fillChunkShare(WorldGenLevel level, BoundingBox chunk, int minX, int minY, int minZ, int maxX,
                                        int maxY, int maxZ, BlockState shell, BlockState inside, boolean existingOnly,
                                        Operation<Void> original) {
        if (!VirtualLevels.is(level)) {
            original.call(level, chunk, minX, minY, minZ, maxX, maxY, maxZ, shell, inside, existingOnly);
            return;
        }
        StructureBoxes.Mapping mapping = StructureBoxes.Mapping.of(getWorldX(0, 0), getWorldX(1, 0), getWorldX(0, 1),
                getWorldY(0), getWorldY(1), getWorldZ(0, 0), getWorldZ(1, 0), getWorldZ(0, 1));
        StructureBoxes.fill(level, mapping, (state, x, y, z) -> placeBlock(level, state, x, y, z, chunk), chunk,
                minX, minY, minZ, maxX, maxY, maxZ, shell, inside, existingOnly);
    }
}
