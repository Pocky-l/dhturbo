package com.pockyl.dhturbo.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.pockyl.dhturbo.surface.StructureBoxes;
import com.pockyl.dhturbo.surface.VirtualLevels;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

/**
 * A distant monument floods the chunk's share of its rooms only (see {@link StructureBoxes}): filling them with water
 * was most of its cost and a tenth of all garbage of a horizon.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$OceanMonumentPiece")
public abstract class OceanMonumentPieceMixin extends StructurePiece {
    @Shadow
    @Final
    protected static BlockState FILL_BLOCK;
    @Shadow
    @Final
    protected static Set<Block> FILL_KEEP;

    private OceanMonumentPieceMixin(StructurePieceType type, int depth, BoundingBox box) {
        super(type, depth, box);
    }

    @WrapMethod(method = "generateWaterBox")
    private void dhturbo$floodChunkShare(WorldGenLevel level, BoundingBox chunk, int minX, int minY, int minZ, int maxX,
                                         int maxY, int maxZ, Operation<Void> original) {
        if (!VirtualLevels.is(level)) {
            original.call(level, chunk, minX, minY, minZ, maxX, maxY, maxZ);
            return;
        }
        StructureBoxes.Mapping mapping = StructureBoxes.Mapping.of(getWorldX(0, 0), getWorldX(1, 0), getWorldX(0, 1),
                getWorldY(0), getWorldY(1), getWorldZ(0, 0), getWorldZ(1, 0), getWorldZ(0, 1));
        StructureBoxes.fillWater(level, mapping, chunk, minX, minY, minZ, maxX, maxY, maxZ, FILL_BLOCK,
                Blocks.AIR.defaultBlockState(), FILL_KEEP);
    }
}
