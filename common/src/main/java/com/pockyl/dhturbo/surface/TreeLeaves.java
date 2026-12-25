package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MangroveLeavesBlock;
import net.minecraft.world.level.block.MangroveRootsBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.TintedParticleLeavesBlock;
import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

import com.pockyl.dhturbo.world.version.WorldgenApi;

import java.util.Arrays;
import java.util.Set;

/**
 * What vanilla does after growing a tree, on a virtual level: it walks through the leaves from the logs, writes every
 * leaf's distance to the nearest log and then lets the blocks around the tree react to it. That took more than half of
 * all the time vegetation needs, through sets of positions, for a number that decides about decay and is never seen.
 * <p>
 * Here leaves keep the distance they were placed with (one state per kind of leaf also keeps the palettes of Distant
 * Horizons small), and the walk only happens, on flat arrays, when a block in or around the tree can change at all: vines,
 * tall grass and other plants, not air, leaves, wood and earth. The terrain itself never does.
 * <p>
 * Not thread-safe; one per level.
 */
final class TreeLeaves {
    /** The distance at which leaves are out of reach of a log. */
    private static final int TOO_FAR = 7;
    private static final Direction[] DIRECTIONS = Direction.values();
    /** For the caller: nothing left to do. */
    private static final DiscreteVoxelShape DONE = new BitSetDiscreteVoxelShape(1, 1, 1);
    /** Vanilla's order of going over the sides of a tree: along Z, along Y, along X. */
    private static final Direction[][] SIDES = {{Direction.NORTH, Direction.SOUTH}, {Direction.DOWN, Direction.UP},
            {Direction.WEST, Direction.EAST}};
    /** Kinds of blocks: the distance they give (or {@link #NO_DISTANCE}), and whether neighbours can change them. */
    private static final int DISTANCE_MASK = 15;
    private static final int NO_DISTANCE = 15;
    private static final int CHANGES = 16;

    private final VirtualLevel level;
    private final Reference2ByteOpenHashMap<BlockState> kinds = new Reference2ByteOpenHashMap<>();
    private final IntArrayList[] byDistance = new IntArrayList[TOO_FAR];
    private boolean[] part = new boolean[0];
    private boolean[] walked = new boolean[0];
    private byte[] waiting = new byte[0];
    private BoundingBox box;
    private int sizeX;
    private int sizeY;
    private int sizeZ;
    private boolean changes;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos beside = new BlockPos.MutableBlockPos();

    TreeLeaves(VirtualLevel level) {
        this.level = level;
        kinds.defaultReturnValue((byte) -1);
        for (int i = 0; i < byDistance.length; i++) {
            byDistance[i] = new IntArrayList();
        }
    }

    /**
     * Lets the blocks around a grown tree react to it, and those of the tree to them: its logs, what was hung on it, its
     * roots and the leaves within reach of a log.
     *
     * @return the shape whose sides vanilla still has to update: always an empty one
     */
    DiscreteVoxelShape settle(BoundingBox box, Set<BlockPos> logs, Set<BlockPos> decorations, Set<BlockPos> roots) {
        if (!level.placed().unsettled(box)) {
            return DONE;
        }
        this.box = box;
        this.sizeX = box.getXSpan();
        this.sizeY = box.getYSpan();
        this.sizeZ = box.getZSpan();
        this.changes = false;
        // Left over when a mod's block threw in the middle of the last tree.
        for (IntArrayList waitingBlocks : byDistance) {
            waitingBlocks.clear();
        }
        int size = sizeX * sizeY * sizeZ;
        if (part.length < size) {
            part = new boolean[size];
            walked = new boolean[size];
            waiting = new byte[size];
        } else {
            Arrays.fill(part, 0, size, false);
            Arrays.fill(walked, 0, size, false);
        }
        Arrays.fill(waiting, 0, size, (byte) TOO_FAR);
        for (BlockPos pos : decorations) {
            join(pos);
        }
        for (BlockPos pos : roots) {
            join(pos);
        }
        for (BlockPos pos : logs) {
            if (box.isInside(pos)) {
                push(index(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ()), 0);
            }
        }
        walk();
        if (changes) {
            sides(0, sizeX, sizeY, sizeZ);
            sides(1, sizeZ, sizeX, sizeY);
            sides(2, sizeY, sizeZ, sizeX);
        }
        return DONE;
    }

    /**
     * {@code StructureTemplate.updateShapeAtEdge} for the sides along one axis, in its order ({@code DiscreteVoxelShape
     * .forAllFaces}), leaving out the pairs in which neither block can change.
     */
    private void sides(int axis, int outer, int middle, int inner) {
        for (int a = 0; a < outer; a++) {
            for (int b = 0; b < middle; b++) {
                boolean before = false;
                for (int c = 0; c <= inner; c++) {
                    boolean here = c != inner && part[switch (axis) {
                        case 0 -> index(a, b, c);
                        case 1 -> index(b, c, a);
                        default -> index(c, a, b);
                    }];
                    if (here != before) {
                        int at = here ? c : c - 1;
                        Direction side = SIDES[axis][here ? 0 : 1];
                        switch (axis) {
                            case 0 -> react(a, b, at, side);
                            case 1 -> react(b, at, a, side);
                            default -> react(at, a, b, side);
                        }
                    }
                    before = here;
                }
            }
        }
    }

    private void react(int x, int y, int z, Direction side) {
        pos.set(box.minX() + x, box.minY() + y, box.minZ() + z);
        beside.setWithOffset(pos, side);
        BlockState state = level.blockState(pos);
        BlockState other = level.blockState(beside);
        boolean changes = changes(kind(state));
        boolean otherChanges = changes(kind(other));
        if (changes) {
            BlockState changed = WorldgenApi.updateShape(state, side, other, level.view, pos, beside);
            if (changed != state) {
                level.view.setBlock(pos, changed, Block.UPDATE_CLIENTS);
                state = changed;
            }
        }
        if (otherChanges) {
            BlockState changed = WorldgenApi.updateShape(other, side.getOpposite(), state, level.view, beside, pos);
            if (changed != other) {
                level.view.setBlock(beside, changed, Block.UPDATE_CLIENTS);
            }
        }
    }

    private int index(int x, int y, int z) {
        return x + (z + y * sizeZ) * sizeX;
    }

    private void push(int index, int distance) {
        if (distance < waiting[index]) {
            waiting[index] = (byte) distance;
            byDistance[distance].add(index);
        }
    }

    /** A block of the tree the walk does not start from. */
    private void join(BlockPos pos) {
        if (!box.isInside(pos)) {
            return;
        }
        part[index(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ())] = true;
        if (!changes) {
            boolean own = changes(kind(level.blockState(pos)));
            for (Direction direction : DIRECTIONS) {
                own |= changes(kind(level.blockState(pos.getX() + direction.getStepX(), pos.getY() + direction.getStepY(),
                        pos.getZ() + direction.getStepZ())));
            }
            changes = own;
        }
    }

    private void walk() {
        int distance = 0;
        while (distance < TOO_FAR) {
            IntArrayList next = byDistance[distance];
            if (next.isEmpty()) {
                distance++;
                continue;
            }
            int index = next.popInt();
            if (walked[index]) {
                continue;
            }
            walked[index] = true;
            part[index] = true;
            int x = index % sizeX;
            int z = index / sizeX % sizeZ;
            int y = index / (sizeX * sizeZ);
            if (!changes) {
                changes = changes(kind(level.blockState(box.minX() + x, box.minY() + y, box.minZ() + z)));
            }
            int nearest = distance;
            for (Direction direction : DIRECTIONS) {
                int toX = x + direction.getStepX();
                int toY = y + direction.getStepY();
                int toZ = z + direction.getStepZ();
                boolean inside = toX >= 0 && toY >= 0 && toZ >= 0 && toX < sizeX && toY < sizeY && toZ < sizeZ;
                int to = inside ? index(toX, toY, toZ) : -1;
                if (inside ? part[to] : changes) {
                    continue;
                }
                int kind = kind(level.blockState(box.minX() + toX, box.minY() + toY, box.minZ() + toZ));
                changes |= changes(kind);
                if (inside && (kind & DISTANCE_MASK) != NO_DISTANCE) {
                    // Another tree's log starts over from there.
                    int reached = Math.min(kind & DISTANCE_MASK, distance + 1);
                    if (reached < TOO_FAR) {
                        push(to, reached);
                        nearest = Math.min(nearest, reached);
                    }
                }
            }
            distance = nearest;
        }
    }

    private static boolean changes(int kind) {
        return (kind & CHANGES) != 0;
    }

    private int kind(BlockState state) {
        int kind = kinds.getByte(state);
        if (kind < 0) {
            kind = LeavesBlock.getOptionalDistanceAt(state).orElse(NO_DISTANCE) | (settled(state) ? 0 : CHANGES);
            kinds.put(state, (byte) kind);
        }
        return kind;
    }

    /**
     * Whether nothing placed beside the block ever changes it. Goes by the exact class: a mod's block that extends one
     * of these may react to its neighbours.
     */
    static boolean settled(BlockState state) {
        Class<?> type = state.getBlock().getClass();
        return type == AirBlock.class || type == TintedParticleLeavesBlock.class || type == Block.class || type == RotatedPillarBlock.class
                || type == LiquidBlock.class || type == UntintedParticleLeavesBlock.class || type == MangroveLeavesBlock.class
                || type == MangroveRootsBlock.class
                || state.getBlock() instanceof SnowyDirtBlock && !state.getValue(SnowyDirtBlock.SNOWY);
    }
}
