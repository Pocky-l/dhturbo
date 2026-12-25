package com.pockyl.dhturbo.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlackstoneReplaceProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockAgeProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.GravityProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.LavaSubmergedBlockProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.NopProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProtectedBlockProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The box fills and templates of structure pieces, limited to the chunk being built beforehand instead of block by block.
 * <p>
 * A piece is placed once per chunk it touches, and vanilla then walks all of its boxes and drops every block outside
 * the chunk: an ocean monument spans 16 to 25 chunks, so 24 of 25 blocks it computes (and an object for each) are
 * thrown away. On the virtual level the walk covers the chunk's share only; the blocks set, and their order, are
 * vanilla's.
 */
public final class StructureBoxes {
    private StructureBoxes() {
    }

    /**
     * The piece's own coordinates to the world's, from {@code StructurePiece.getWorldX/Y/Z} at the origin and one block
     * along each axis: pieces turn in quarter circles, so each horizontal axis of the world follows one of the piece's.
     */
    public record Mapping(int originX, int alongX, int acrossX, int originY, int upY, int originZ, int alongZ, int acrossZ) {
        /** {@code (1, 0)} and {@code (0, 1)} are the piece's x and z. */
        public static Mapping of(int x00, int x10, int x01, int y0, int y1, int z00, int z10, int z01) {
            return new Mapping(x00, x10 - x00, x01 - x00, y0, y1 - y0, z00, z10 - z00, z01 - z00);
        }

        int x(int x, int z) {
            return originX + alongX * x + acrossX * z;
        }

        int y(int y) {
            return originY + upY * y;
        }

        int z(int x, int z) {
            return originZ + alongZ * x + acrossZ * z;
        }
    }

    /** {@code StructurePiece.placeBlock}, for what it does to the state and other mods' changes to it. */
    public interface Placer {
        void place(BlockState state, int x, int y, int z);
    }

    /** The part of a box of the piece (in its coordinates, inclusive) inside a chunk's box. */
    private record Clip(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        /** Null when nothing of the box is inside. */
        @Nullable
        static Clip of(Mapping mapping, BoundingBox chunk, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            int[] x = {minX, maxX};
            int[] y = {minY, maxY};
            int[] z = {minZ, maxZ};
            limit(y, mapping.originY, mapping.upY, chunk.minY(), chunk.maxY());
            if (mapping.alongX != 0) {
                limit(x, mapping.originX, mapping.alongX, chunk.minX(), chunk.maxX());
            } else {
                limit(z, mapping.originX, mapping.acrossX, chunk.minX(), chunk.maxX());
            }
            if (mapping.alongZ != 0) {
                limit(x, mapping.originZ, mapping.alongZ, chunk.minZ(), chunk.maxZ());
            } else {
                limit(z, mapping.originZ, mapping.acrossZ, chunk.minZ(), chunk.maxZ());
            }
            return x[0] > x[1] || y[0] > y[1] || z[0] > z[1] ? null : new Clip(x[0], y[0], z[0], x[1], y[1], z[1]);
        }

        /** Keeps the values {@code v} of the range with {@code origin + step * v} between min and max; step is 1 or -1. */
        private static void limit(int[] range, int origin, int step, int min, int max) {
            range[0] = Math.max(range[0], step > 0 ? min - origin : origin - max);
            range[1] = Math.min(range[1], step > 0 ? max - origin : origin - min);
        }
    }

    /** {@code StructurePiece.generateBox} with a state for the box's shell and one for its inside. */
    public static void fill(WorldGenLevel level, Mapping mapping, Placer placer, BoundingBox chunk, int minX, int minY,
                            int minZ, int maxX, int maxY, int maxZ, BlockState shell, BlockState inside, boolean existingOnly) {
        Clip clip = Clip.of(mapping, chunk, minX, minY, minZ, maxX, maxY, maxZ);
        if (clip == null) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = clip.minY; y <= clip.maxY; y++) {
            for (int x = clip.minX; x <= clip.maxX; x++) {
                for (int z = clip.minZ; z <= clip.maxZ; z++) {
                    if (existingOnly
                            && level.getBlockState(pos.set(mapping.x(x, z), mapping.y(y), mapping.z(x, z))).isAir()) {
                        continue;
                    }
                    boolean inner = y != minY && y != maxY && x != minX && x != maxX && z != minZ && z != maxZ;
                    placer.place(inner ? inside : shell, x, y, z);
                }
            }
        }
    }

    /** {@code OceanMonumentPiece.generateWaterBox}: water below the sea, air above, monument blocks kept. */
    public static void fillWater(WorldGenLevel level, Mapping mapping, BoundingBox chunk, int minX, int minY, int minZ,
                                 int maxX, int maxY, int maxZ, BlockState water, BlockState air, Set<Block> keep) {
        Clip clip = Clip.of(mapping, chunk, minX, minY, minZ, maxX, maxY, maxZ);
        if (clip == null) {
            return;
        }
        int seaLevel = level.getSeaLevel();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = clip.minY; y <= clip.maxY; y++) {
            for (int x = clip.minX; x <= clip.maxX; x++) {
                for (int z = clip.minZ; z <= clip.maxZ; z++) {
                    pos.set(mapping.x(x, z), mapping.y(y), mapping.z(x, z));
                    BlockState state = level.getBlockState(pos);
                    if (!keep.contains(state.getBlock())) {
                        level.setBlock(pos, pos.getY() >= seaLevel && state != water ? air : water, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    /** Vanilla's processors that decide about each block from its place alone, whatever the others are. */
    private static final Set<Class<?>> BLOCK_BY_BLOCK = Set.of(BlackstoneReplaceProcessor.class, BlockAgeProcessor.class,
            BlockIgnoreProcessor.class, BlockRotProcessor.class, GravityProcessor.class, JigsawReplacementProcessor.class,
            LavaSubmergedBlockProcessor.class, NopProcessor.class, ProtectedBlockProcessor.class, RuleProcessor.class);

    /**
     * The blocks of a template that land in the chunk being built. Vanilla runs every block of the template through its
     * processors for each chunk and drops the ones outside afterwards. All blocks when a processor looks at more than
     * its own block (capped ones, those of mods), or the settings carry one random for the whole template.
     */
    public static List<StructureTemplate.StructureBlockInfo> inChunk(List<StructureTemplate.StructureBlockInfo> blocks,
                                                                     BlockPos offset, StructurePlaceSettings settings) {
        BoundingBox chunk = settings.getBoundingBox();
        if (chunk == null || blocks.isEmpty() || settings.getRandom(BlockPos.ZERO) == settings.getRandom(BlockPos.ZERO)) {
            return blocks;
        }
        for (StructureProcessor processor : settings.getProcessors()) {
            if (!BLOCK_BY_BLOCK.contains(processor.getClass())) {
                return blocks;
            }
        }
        List<StructureTemplate.StructureBlockInfo> inside = new ArrayList<>(blocks.size());
        for (StructureTemplate.StructureBlockInfo block : blocks) {
            BlockPos pos = StructureTemplate.calculateRelativePosition(settings, block.pos());
            int x = pos.getX() + offset.getX();
            int z = pos.getZ() + offset.getZ();
            // Heights stay in: the gravity processor changes them.
            if (x >= chunk.minX() && x <= chunk.maxX() && z >= chunk.minZ() && z <= chunk.maxZ()) {
                inside.add(block);
            }
        }
        // An empty template counts as not placed, and a list of templates ends there: one block, dropped later, keeps it.
        return inside.isEmpty() ? blocks.subList(0, 1) : inside;
    }
}
