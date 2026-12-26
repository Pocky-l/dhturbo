package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * The blocks placed on a {@link VirtualLevel}: arrays of 8x8x8 blocks, made where something is placed. Features ask for
 * a dozen blocks for each one they place, so a lookup has to cost next to nothing; a map keyed by position took a tenth
 * of the time vegetation needs and most of its garbage.
 * <p>
 * Not thread-safe.
 */
final class PlacedBlocks {
    /** Sees every placed block, air (something was removed) included. */
    @FunctionalInterface
    interface Visitor {
        void block(int x, int y, int z, BlockState state);
    }

    private static final int CUBE_BITS = 3;
    private static final int CUBE = 1 << CUBE_BITS;
    private static final int CUBE_MASK = CUBE - 1;
    /** Chunks remembered for the next lookup: a crown stands in up to four at once. */
    private static final int RECENT_BITS = 2;
    private static final int RECENT = 1 << RECENT_BITS;
    /** No chunk: far outside every world. */
    private static final long NONE = ChunkPos.asLong(Integer.MIN_VALUE, Integer.MIN_VALUE);

    /**
     * Cubes given back, empty, for the next level: they were a sixth of all garbage while a view fills, and what is alive when
     * the collector stops the game makes that stop longer. At most 8 MB.
     */
    private static final ArrayDeque<BlockState[]> SPARE = new ArrayDeque<>();
    private static final int MAX_SPARE = 4096;
    /** Chunks given back, without their cubes, about 2 KB each. */
    private static final ArrayDeque<Chunk> SPARE_CHUNKS = new ArrayDeque<>();
    private static final int MAX_SPARE_CHUNKS = 1024;

    private final int minY;
    private final int height;
    private final int layers;
    private final Long2ObjectOpenHashMap<Chunk> chunks = new Long2ObjectOpenHashMap<>();
    private final long[] recentKeys = new long[RECENT * RECENT];
    private final Chunk[] recent = new Chunk[RECENT * RECENT];
    /** Blocks above or below the world: pieces of structures may reach out of it. */
    @Nullable
    private Long2ObjectOpenHashMap<BlockState> outside;
    private BlockState lastState;
    private boolean lastSettled;
    private int written;

    PlacedBlocks(int minY, int height) {
        this.minY = minY;
        this.height = height;
        this.layers = height + CUBE - 1 >> CUBE_BITS;
        Arrays.fill(recentKeys, NONE);
    }

    private static final class Chunk {
        private final BlockState[][] cubes;
        /** Per cube: whether it got a block that may change when something is placed beside it. */
        private final boolean[] unsettled;
        /** Per column: one above the highest block placed there, or {@code Integer.MIN_VALUE}. */
        private final int[] tops = new int[16 * 16];

        Chunk(int layers) {
            cubes = new BlockState[layers << 2][];
            unsettled = new boolean[layers << 2];
            Arrays.fill(tops, Integer.MIN_VALUE);
        }
    }

    private static int recentSlot(int chunkX, int chunkZ) {
        return chunkX & RECENT - 1 | (chunkZ & RECENT - 1) << RECENT_BITS;
    }

    @Nullable
    private Chunk chunk(int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        int slot = recentSlot(chunkX, chunkZ);
        if (recentKeys[slot] != key) {
            recentKeys[slot] = key;
            recent[slot] = chunks.get(key);
        }
        return recent[slot];
    }

    private static int cube(int x, int layer, int z) {
        return layer << 2 | x >> CUBE_BITS & 1 | (z >> CUBE_BITS & 1) << 1;
    }

    private static int cell(int x, int y, int z) {
        return (y & CUBE_MASK) << 2 * CUBE_BITS | (z & CUBE_MASK) << CUBE_BITS | x & CUBE_MASK;
    }

    /** The block placed there, or null. */
    @Nullable
    BlockState get(int x, int y, int z) {
        int fromBottom = y - minY;
        if (fromBottom < 0 || fromBottom >= height) {
            return outside == null ? null : outside.get(BlockPos.asLong(x, y, z));
        }
        Chunk chunk = chunk(x >> 4, z >> 4);
        if (chunk == null) {
            return null;
        }
        BlockState[] cube = chunk.cubes[cube(x, fromBottom >> CUBE_BITS, z)];
        return cube == null ? null : cube[cell(x, fromBottom, z)];
    }

    /** One above the highest block placed in the column (blocks removed since still count), or {@code Integer.MIN_VALUE}. */
    int top(int x, int z) {
        Chunk chunk = chunk(x >> 4, z >> 4);
        return chunk == null ? Integer.MIN_VALUE : chunk.tops[x & 15 | (z & 15) << 4];
    }

    /** How often {@link #set} was called: whether anything was placed since. */
    int written() {
        return written;
    }

    void set(int x, int y, int z, BlockState state) {
        written++;
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        Chunk chunk = chunk(chunkX, chunkZ);
        if (chunk == null) {
            chunk = emptyChunk(layers);
            chunks.put(ChunkPos.asLong(chunkX, chunkZ), chunk);
            recent[recentSlot(chunkX, chunkZ)] = chunk;
        }
        if (!state.isAir()) {
            int column = x & 15 | (z & 15) << 4;
            chunk.tops[column] = Math.max(chunk.tops[column], y + 1);
        }
        int fromBottom = y - minY;
        if (fromBottom < 0 || fromBottom >= height) {
            if (outside == null) {
                outside = new Long2ObjectOpenHashMap<>();
            }
            outside.put(BlockPos.asLong(x, y, z), state);
            return;
        }
        int index = cube(x, fromBottom >> CUBE_BITS, z);
        BlockState[] cube = chunk.cubes[index];
        if (cube == null) {
            cube = emptyCube();
            chunk.cubes[index] = cube;
        }
        cube[cell(x, fromBottom, z)] = state;
        if (state != lastState) {
            lastState = state;
            lastSettled = TreeLeaves.settled(state);
        }
        chunk.unsettled[index] |= !lastSettled;
    }

    private static Chunk emptyChunk(int layers) {
        Chunk chunk;
        synchronized (SPARE_CHUNKS) {
            chunk = SPARE_CHUNKS.pollLast();
        }
        // Dimensions differ in height.
        return chunk != null && chunk.cubes.length == layers << 2 ? chunk : new Chunk(layers);
    }

    private static BlockState[] emptyCube() {
        BlockState[] cube;
        synchronized (SPARE) {
            cube = SPARE.pollLast();
        }
        return cube != null ? cube : new BlockState[CUBE * CUBE * CUBE];
    }

    /** Forgets all blocks. Only once nobody reads this level any more: its arrays go to other levels. */
    void release() {
        for (Chunk chunk : chunks.values()) {
            for (BlockState[] cube : chunk.cubes) {
                if (cube != null) {
                    Arrays.fill(cube, null);
                    synchronized (SPARE) {
                        if (SPARE.size() < MAX_SPARE) {
                            SPARE.addLast(cube);
                        }
                    }
                }
            }
            Arrays.fill(chunk.cubes, null);
            Arrays.fill(chunk.unsettled, false);
            Arrays.fill(chunk.tops, Integer.MIN_VALUE);
            synchronized (SPARE_CHUNKS) {
                if (SPARE_CHUNKS.size() < MAX_SPARE_CHUNKS) {
                    SPARE_CHUNKS.addLast(chunk);
                }
            }
        }
        chunks.clear();
        Arrays.fill(recentKeys, NONE);
        Arrays.fill(recent, null);
        outside = null;
    }

    /**
     * Whether a block placed in or right beside the box may change when something is placed next to it: vines, tall grass
     * and other plants. True when in doubt.
     */
    boolean unsettled(BoundingBox box) {
        if (outside != null) {
            return true;
        }
        int fromLayer = Math.max(0, box.minY() - 1 - minY >> CUBE_BITS);
        int toLayer = Math.min(layers - 1, box.maxY() + 1 - minY >> CUBE_BITS);
        for (int cubeZ = box.minZ() - 1 >> CUBE_BITS; cubeZ <= box.maxZ() + 1 >> CUBE_BITS; cubeZ++) {
            for (int cubeX = box.minX() - 1 >> CUBE_BITS; cubeX <= box.maxX() + 1 >> CUBE_BITS; cubeX++) {
                Chunk chunk = chunk(cubeX >> 1, cubeZ >> 1);
                if (chunk == null) {
                    continue;
                }
                for (int layer = fromLayer; layer <= toLayer; layer++) {
                    if (chunk.unsettled[layer << 2 | cubeX & 1 | (cubeZ & 1) << 1]) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Shows the blocks placed in the columns from {@code (minX, minZ)} to {@code (maxX, maxZ)}, both included. */
    void forEach(int minX, int minZ, int maxX, int maxZ, Visitor visitor) {
        for (Long2ObjectMap.Entry<Chunk> entry : chunks.long2ObjectEntrySet()) {
            int chunkX = ChunkPos.getX(entry.getLongKey()) << 4;
            int chunkZ = ChunkPos.getZ(entry.getLongKey()) << 4;
            if (chunkX > maxX || chunkX + 15 < minX || chunkZ > maxZ || chunkZ + 15 < minZ) {
                continue;
            }
            BlockState[][] cubes = entry.getValue().cubes;
            for (int index = 0; index < cubes.length; index++) {
                BlockState[] cube = cubes[index];
                if (cube == null) {
                    continue;
                }
                int fromX = chunkX + ((index & 1) << CUBE_BITS);
                int fromZ = chunkZ + ((index >> 1 & 1) << CUBE_BITS);
                if (fromX > maxX || fromX + CUBE_MASK < minX || fromZ > maxZ || fromZ + CUBE_MASK < minZ) {
                    continue;
                }
                int fromY = minY + (index >> 2 << CUBE_BITS);
                for (int cell = 0; cell < cube.length; cell++) {
                    BlockState state = cube[cell];
                    if (state == null) {
                        continue;
                    }
                    int x = fromX + (cell & CUBE_MASK);
                    int z = fromZ + (cell >> CUBE_BITS & CUBE_MASK);
                    if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                        visitor.block(x, fromY + (cell >> 2 * CUBE_BITS), z, state);
                    }
                }
            }
        }
        if (outside != null) {
            for (Long2ObjectMap.Entry<BlockState> entry : outside.long2ObjectEntrySet()) {
                int x = BlockPos.getX(entry.getLongKey());
                int z = BlockPos.getZ(entry.getLongKey());
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                    visitor.block(x, BlockPos.getY(entry.getLongKey()), z, entry.getValue());
                }
            }
        }
    }

    /** Shows every placed block. */
    void forEach(Visitor visitor) {
        forEach(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, visitor);
    }
}
