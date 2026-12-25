package com.pockyl.dhturbo.compare;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.WorkerPool;
import com.pockyl.dhturbo.surface.ColumnBuilder;
import com.pockyl.dhturbo.surface.NoiseBinder;
import com.pockyl.dhturbo.world.version.WorldgenApi;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Developer tool: a fingerprint of the same tiles for every build of the mod, so work on speed can show that not one
 * block changed, and what the tiles cost in processor time and garbage. Tiles are built one after another (each on every
 * worker): what they contain then does not depend on timing.
 * <p>
 * A leaf's distance to its log is left out: nothing in the distance shows it.
 */
final class GoldenTiles {
    private static final int TILE_WIDTH = 64;
    /** Hashes of the states' names: making the names anew was a third of the garbage this tool reported. */
    private static final Map<BlockState, Integer> NAMES = new ConcurrentHashMap<>();
    private static final int RANGE = 20_000;
    private static final int WARM_UP = 12;
    /** Runs of up to this many tiles per detail level only check fingerprints: no warm-up. */
    private static final int UNTIMED = 8;

    private GoldenTiles() {
    }

    static List<String> run(MinecraftServer server, int tiles) {
        List<String> costs = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        List<String> wanted = List.of(System.getProperty(DhTurbo.MOD_ID + ".compare.goldenLevels", "").split(","));
        for (ServerLevel level : server.getAllLevels()) {
            if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)) {
                continue;
            }
            String name = level.dimension().location().getPath();
            if (!wanted.contains(name)) {
                continue;
            }
            int maxDetail = ColumnBuilder.profiled(level.dimensionType()) ? 3 : 6;
            ColumnBuilder warm = builder(level, generator);
            for (int n = 0; tiles > UNTIMED && n < WARM_UP * (maxDetail + 1); n++) {
                build(warm, 100_000 + n * 2048, 100_000, n % (maxDetail + 1));
            }
            ColumnBuilder builder = builder(level, generator);
            for (int detail = 0; detail <= maxDetail; detail++) {
                Random random = new Random(1000L + detail);
                int width = TILE_WIDTH << detail;
                System.gc();
                long cpu = cpuNanos();
                long memory = allocated();
                long start = System.nanoTime();
                long[] results = new long[tiles];
                int[] minX = new int[tiles];
                int[] minZ = new int[tiles];
                for (int t = 0; t < tiles; t++) {
                    minX[t] = Math.floorDiv(random.nextInt(2 * RANGE) - RANGE, width) * width;
                    minZ[t] = Math.floorDiv(random.nextInt(2 * RANGE) - RANGE, width) * width;
                    results[t] = build(builder, minX[t], minZ[t], detail);
                }
                costs.add(String.format(Locale.ROOT, "cost %s detail %d: CPU %.1f ms, wall %.1f ms, garbage %.1f MB per tile",
                        name, detail, (cpuNanos() - cpu) / 1e6 / tiles, (System.nanoTime() - start) / 1e6 / tiles,
                        (allocated() - memory) / 1048576.0 / tiles));
                for (int t = 0; t < tiles; t++) {
                    hashes.add(String.format(Locale.ROOT, "tile %s detail %d at %d %d: %016x", name, detail, minX[t], minZ[t],
                            results[t]));
                }
            }
        }
        costs.addAll(hashes);
        return costs;
    }

    private static ColumnBuilder builder(ServerLevel level, NoiseBasedChunkGenerator generator) {
        return new ColumnBuilder(generator, level.registryAccess(), level.dimensionType(), level.getSeed(),
                UnaryOperator.identity(), level.getStructureManager(), NoiseBinder.of(level));
    }

    private static long build(ColumnBuilder builder, int minX, int minZ, int detail) {
        return WorkerPool.get().submit(() -> {
            long[] hash = {1};
            builder.build(minX, minZ, 1 << detail, TILE_WIDTH, (i, j, biome, layers) -> {
                long column = WorldgenApi.name(biome).hashCode();
                for (ColumnBuilder.Layer layer : layers) {
                    column = column * 31 + NAMES.computeIfAbsent(layer.state(), state -> plain(state).toString().hashCode());
                    column = column * 31 + layer.skyLight();
                    column = column * 31 + layer.bottom();
                    column = column * 31 + layer.top();
                }
                hash[0] = hash[0] * 1_000_003 + column;
            });
            return hash[0];
        }).join();
    }

    /** Without the distance between leaves and logs: distant trees do not have it, and nobody can see it. */
    static BlockState plain(BlockState state) {
        return state.hasProperty(BlockStateProperties.DISTANCE) ? state.setValue(BlockStateProperties.DISTANCE, 7) : state;
    }

    private static long cpuNanos() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    /** Bytes allocated so far by the generator's threads that are still alive. */
    private static long allocated() {
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long total = 0;
        for (java.lang.management.ThreadInfo info : threads.getThreadInfo(threads.getAllThreadIds(), 0)) {
            if (info != null && info.getThreadName().startsWith("DH Turbo")) {
                total += Math.max(0, threads.getThreadAllocatedBytes(info.getThreadId()));
            }
        }
        return total;
    }
}
