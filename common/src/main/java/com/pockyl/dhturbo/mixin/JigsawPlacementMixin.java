package com.pockyl.dhturbo.mixin;

import com.pockyl.dhturbo.surface.JigsawAssembler;
import net.minecraft.core.Registry;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Hands the layout of a distant jigsaw structure to {@link JigsawAssembler}, which gives the same pieces much faster.
 * The start piece, and whatever other mods do around it, stays vanilla's; the game's own generation passes through.
 */
@Mixin(JigsawPlacement.class)
public abstract class JigsawPlacementMixin {
    @Inject(method = "addPieces(Lnet/minecraft/world/level/levelgen/RandomState;IZLnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/world/level/LevelHeightAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/Registry;Lnet/minecraft/world/level/levelgen/structure/PoolElementStructurePiece;Ljava/util/List;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)V",
            at = @At("HEAD"), cancellable = true)
    private static void dhturbo$assemble(RandomState randomState, int maxDepth, boolean useExpansionHack,
                                         ChunkGenerator chunkGenerator, StructureTemplateManager templates,
                                         LevelHeightAccessor level, RandomSource random, Registry<StructureTemplatePool> pools,
                                         PoolElementStructurePiece startPiece, List<PoolElementStructurePiece> pieces,
                                         VoxelShape free, PoolAliasLookup aliases, LiquidSettings liquidSettings,
                                         CallbackInfo callback) {
        if (JigsawAssembler.assemble(randomState, maxDepth, useExpansionHack, chunkGenerator, templates, level, random, pools,
                startPiece, pieces, free, aliases, liquidSettings)) {
            callback.cancel();
        }
    }
}
