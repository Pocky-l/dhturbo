package com.pockyl.dhturbo.surface;

import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Collects the blocks that end up in the columns of a tile, one per height. A wide column holds many blocks of the world
 * at the same height; the one nearest to the column's own corner stands for them (its {@code rank}), so that the result
 * does not depend on the order the blocks come in. Of two blocks with the same rank the later one counts.
 */
final class ColumnStacks {
    private static final int STEP = 8;

    private final Stack[] stacks;

    ColumnStacks(int columns) {
        this.stacks = new Stack[columns];
    }

    /** The blocks of one column. */
    static final class Stack {
        private int bottom;
        private BlockState[] blocks;
        private byte[] ranks;

        private Stack(int y) {
            bottom = Math.floorDiv(y, STEP) * STEP;
            blocks = new BlockState[2 * STEP];
            ranks = new byte[2 * STEP];
        }

        /** Height of the first entry of {@link #blocks}. */
        int bottom() {
            return bottom;
        }

        /** Blocks from {@link #bottom} up, null where there is none. */
        BlockState[] blocks() {
            return blocks;
        }

        private void put(int y, int rank, BlockState state) {
            if (y < bottom) {
                int more = Math.max(blocks.length, Mth.positiveCeilDiv(bottom - y, STEP) * STEP);
                blocks = moved(more);
                byte[] old = ranks;
                ranks = new byte[blocks.length];
                System.arraycopy(old, 0, ranks, more, old.length);
                bottom -= more;
            } else if (y - bottom >= blocks.length) {
                int size = Math.max(2 * blocks.length, Mth.positiveCeilDiv(y - bottom + 1, STEP) * STEP);
                blocks = Arrays.copyOf(blocks, size);
                ranks = Arrays.copyOf(ranks, size);
            }
            int index = y - bottom;
            if (blocks[index] == null || rank <= ranks[index]) {
                blocks[index] = state;
                ranks[index] = (byte) rank;
            }
        }

        private BlockState[] moved(int by) {
            BlockState[] result = new BlockState[blocks.length + by];
            System.arraycopy(blocks, 0, result, by, blocks.length);
            return result;
        }
    }

    /** @param rank 0 for the column's corner, at most 127 */
    void put(int column, int y, int rank, BlockState state) {
        Stack stack = stacks[column];
        if (stack == null) {
            stack = new Stack(y);
            stacks[column] = stack;
        }
        stack.put(y, rank, state);
    }

    @Nullable
    Stack get(int column) {
        return stacks[column];
    }
}
