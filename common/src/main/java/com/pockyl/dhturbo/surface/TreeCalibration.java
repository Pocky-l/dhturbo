package com.pockyl.dhturbo.surface;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.pockyl.dhturbo.DhTurbo;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The distant trees of modded biomes, learnt from the biome's own features. {@link BiomeLook} knows the vanilla biomes by
 * hand and modded ones only by a few tags, so most modded biomes had no trees past tree replay (Regions Unexplored: 44 of
 * 99 biomes that grow trees), and the rest showed oaks or spruces. Once per biome, its surface vegetation is replayed on
 * flat ground made of that biome alone, and the trees that grew give the coverage, blocks, heights and crown shape.
 */
final class TreeCalibration {
    /** Chunks replayed per biome (a square); the outer ring only lets trees grow in from neighbours. */
    private static final int CHUNKS = 8;
    private static final int MEASURED_FROM = 1;
    private static final int MEASURED_TO = CHUNKS - 1;
    private static final int CROWN_REACH = 2;
    private static final int MIN_TREE_HEIGHT = 4;

    private final RealTrees trees;
    private final int ground;
    private final Map<Holder<Biome>, Optional<Learnt>> learnt = new ConcurrentHashMap<>();

    private record Learnt(BiomeLook.Tree tree, double coverage) {
    }

    TreeCalibration(RealTrees trees, int seaLevel) {
        this.trees = trees;
        this.ground = seaLevel + 1;
    }

    /**
     * @param generatorBiome the generator's holder (it has the features)
     * @param look           what the biome looks like otherwise ({@link BiomeLook#of} of the level's holder)
     */
    BiomeLook look(Holder<Biome> generatorBiome, BiomeLook look) {
        if (generatorBiome.unwrapKey().map(key -> key.identifier().getNamespace().equals("minecraft")).orElse(true)) {
            return look;
        }
        Optional<Learnt> known = learnt.get(generatorBiome);
        if (known == null) {
            // Not computeIfAbsent: the replay runs tasks on the pool, which may come back here for another biome.
            known = Optional.ofNullable(learn(generatorBiome));
            learnt.putIfAbsent(generatorBiome, known);
        }
        return known.map(tree -> new BiomeLook(look.top(), look.underwater(), tree.tree(), tree.coverage())).orElse(look);
    }

    @Nullable
    private Learnt learn(Holder<Biome> biome) {
        long start = System.nanoTime();
        VirtualLevel.Terrain flat = new VirtualLevel.Terrain() {
            @Override
            public int ground(int x, int z) {
                return ground;
            }

            @Override
            public BlockState top(int x, int z) {
                return Blocks.GRASS_BLOCK.defaultBlockState();
            }

            @Override
            public Holder<Biome> biome(int x, int y, int z) {
                return biome;
            }
        };
        Long2ObjectMap<BlockState> writes;
        try {
            writes = trees.place(0, 0, CHUNKS * 16, flat);
        } catch (RuntimeException e) {
            DhTurbo.LOGGER.debug("Could not learn the trees of {}", biome, e);
            return null;
        }
        int from = MEASURED_FROM * 16;
        int to = MEASURED_TO * 16;
        // Per measured column: the highest wood or leaves above the ground, and whether a trunk stands on the ground.
        Long2IntMap top = new Long2IntOpenHashMap();
        top.defaultReturnValue(-1);
        Long2IntMap lowestLeaves = new Long2IntOpenHashMap();
        lowestLeaves.defaultReturnValue(Integer.MAX_VALUE);
        LongSet trunks = new LongOpenHashSet();
        Map<Block, Integer> leaves = new HashMap<>();
        Map<Block, Integer> logs = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Long2ObjectMap.Entry<BlockState> entry : writes.long2ObjectEntrySet()) {
            BlockState state = entry.getValue();
            boolean leaf = state.is(BlockTags.LEAVES);
            boolean wood = state.is(BlockTags.LOGS);
            if (!leaf && !wood) {
                continue;
            }
            pos.set(entry.getLongKey());
            if (pos.getX() < from || pos.getX() >= to || pos.getZ() < from || pos.getZ() >= to) {
                continue;
            }
            int relative = pos.getY() - ground;
            if (relative < 0) {
                continue;
            }
            long column = pack(pos.getX(), pos.getZ());
            top.put(column, Math.max(top.get(column), relative + 1));
            if (leaf) {
                leaves.merge(state.getBlock(), 1, Integer::sum);
                lowestLeaves.put(column, Math.min(lowestLeaves.get(column), relative));
            } else {
                logs.merge(state.getBlock(), 1, Integer::sum);
                if (relative == 0) {
                    trunks.add(column);
                }
            }
        }
        int columns = (to - from) * (to - from);
        double coverage = top.size() / (double) columns;
        if (leaves.isEmpty() || trunks.isEmpty() || coverage < 0.003) {
            log(biome, "no trees", start);
            return null;
        }
        // One tree per group of touching trunk columns (2x2 trunks of big trees).
        IntArrayList heights = new IntArrayList();
        IntArrayList crownDepths = new IntArrayList();
        LongSet seen = new LongOpenHashSet();
        for (long trunk : trunks) {
            if (!seen.add(trunk)) {
                continue;
            }
            int height = 0;
            int lowest = Integer.MAX_VALUE;
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            queue.enqueue(trunk);
            while (!queue.isEmpty()) {
                long column = queue.dequeueLong();
                height = Math.max(height, top.get(column));
                int x = unpackX(column);
                int z = unpackZ(column);
                // The crown hangs around the trunk, not over it (the trunk column holds wood up to the top).
                for (int dx = -CROWN_REACH; dx <= CROWN_REACH; dx++) {
                    for (int dz = -CROWN_REACH; dz <= CROWN_REACH; dz++) {
                        lowest = Math.min(lowest, lowestLeaves.get(pack(x + dx, z + dz)));
                    }
                }
                for (long next : new long[]{pack(x + 1, z), pack(x - 1, z), pack(x, z + 1),
                        pack(x, z - 1)}) {
                    if (trunks.contains(next) && seen.add(next)) {
                        queue.enqueue(next);
                    }
                }
            }
            // Fallen logs and stumps lie on the ground too: a tree is tall and carries leaves.
            if (height >= MIN_TREE_HEIGHT && lowest != Integer.MAX_VALUE) {
                heights.add(height);
                crownDepths.add(height - lowest);
            }
        }
        if (heights.isEmpty()) {
            log(biome, "no standing trees", start);
            return null;
        }
        heights.sort(null);
        crownDepths.sort(null);
        int count = heights.size();
        int minHeight = Math.max(3, heights.getInt(count / 4));
        int maxHeight = Math.max(minHeight, heights.getInt(count * 3 / 4));
        int crownDepth = crownDepths.getInt(count / 2);
        double radius = Math.max(1.5, Math.min(6.0, Math.sqrt(top.size() / (count * Math.PI))));
        Block leaf = dominant(leaves);
        Block log = logs.isEmpty() ? Blocks.OAK_LOG : dominant(logs);
        String name = BuiltInRegistries.BLOCK.getKey(leaf).getPath();
        BiomeLook.Shape shape;
        if (crownDepth <= 3 && maxHeight >= 6) {
            shape = BiomeLook.Shape.UMBRELLA;
        } else if (name.contains("spruce") || name.contains("pine") || name.contains("fir") || name.contains("redwood")
                || crownDepth >= 0.75 * maxHeight && radius < 3.5) {
            shape = BiomeLook.Shape.CONE;
        } else {
            shape = radius >= 3.5 ? BiomeLook.Shape.DOME : BiomeLook.Shape.ROUND;
        }
        BiomeLook.Tree tree = new BiomeLook.Tree(leaf.defaultBlockState(), log.defaultBlockState(), minHeight, maxHeight,
                radius, shape);
        double cover = Math.min(0.9, coverage);
        log(biome, String.format(java.util.Locale.ROOT, "%d trees, cover %.2f, %s on %s, %d-%d high, radius %.1f, %s",
                count, cover, name, BuiltInRegistries.BLOCK.getKey(log).getPath(), minHeight, maxHeight, radius, shape), start);
        return new Learnt(tree, cover);
    }

    /** Two ints in a long (chunk or column coordinates); ChunkPos's helpers changed names between versions. */
    static long pack(int x, int z) {
        return (long) x & 0xFFFFFFFFL | (long) z << 32;
    }

    static int unpackX(long packed) {
        return (int) packed;
    }

    static int unpackZ(long packed) {
        return (int) (packed >>> 32);
    }

    private static Block dominant(Map<Block, Integer> counts) {
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private static void log(Holder<Biome> biome, String what, long start) {
        if (DhTurbo.DEBUG) {
            DhTurbo.LOGGER.info("Distant trees of {}: {} ({} ms)", biome.unwrapKey().map(Object::toString).orElse("?"), what,
                    (System.nanoTime() - start) / 1_000_000);
        }
    }
}
