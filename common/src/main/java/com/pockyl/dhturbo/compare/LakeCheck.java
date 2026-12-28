package com.pockyl.dhturbo.compare;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import com.pockyl.dhturbo.surface.ColumnBuilder;
import com.pockyl.dhturbo.surface.RealLakes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Surface lava lakes: finds lakes {@link RealLakes} draws on full-detail tiles and checks whether the real chunks have
 * lava there ({@code -Ddhturbo.compare.lakes=<lakes>}). Lakes that real generation never builds are drawn as orange
 * spots that vanish when the player gets there.
 */
final class LakeCheck {
    private static final int TILE = 64;
    private static final int RANGE = 20_000;
    private static final int MAX_TILES = 2_000;

    private LakeCheck() {
    }

    static List<String> run(ServerLevel level, NoiseBasedChunkGenerator generator, ColumnBuilder builder, int wanted) {
        RealLakes lakes = new RealLakes(generator, builder.sampler(), level.getSeed(), level.registryAccess(),
                level.dimensionType());
        List<String> report = new ArrayList<>();
        report.add("===== Surface lava lakes =====");
        if (lakes.isEmpty()) {
            report.add("No surface lakes in this world's features");
            return report;
        }
        // Two ways to draw: without and with the carver check.
        Random random = new Random(level.getSeed() ^ 0x1A4E);
        int tiles = 0;
        int found = 0;
        int real = 0;
        int[] drawn = new int[2];
        int[] drawnReal = new int[2];
        long[] nanos = new long[2];
        List<String> reasons = new ArrayList<>();
        List<String> examples = new ArrayList<>();
        Map<PlacedFeature, Integer> byFeature = new HashMap<>();
        while (found < wanted && tiles < MAX_TILES) {
            tiles++;
            int minX = Math.floorDiv(random.nextInt(2 * RANGE) - RANGE, TILE) * TILE;
            int minZ = Math.floorDiv(random.nextInt(2 * RANGE) - RANGE, TILE) * TILE;
            RealLakes.Lake[][] plans = new RealLakes.Lake[2][];
            List<RealLakes.Placed> placed = java.util.Collections.synchronizedList(new ArrayList<>());
            for (int mode = 0; mode < 2; mode++) {
                RealLakes.checkCarvers = mode == 1;
                RealLakes.onPlaced = mode == 1 ? placed::add : null;
                long begin = System.nanoTime();
                plans[mode] = lakes.plan(minX, minZ, 1, TILE);
                nanos[mode] += System.nanoTime() - begin;
            }
            RealLakes.onPlaced = null;
            placed.forEach(lake -> byFeature.merge(lake.feature(), 1, Integer::sum));
            RealLakes.checkCarvers = true;
            if (plans[0] == null && plans[1] == null) {
                continue;
            }
            RealLakes.Lake[] union = new RealLakes.Lake[TILE * TILE];
            for (int i = 0; i < union.length; i++) {
                union[i] = plans[1] != null && plans[1][i] != null ? plans[1][i] : plans[0] != null ? plans[0][i] : null;
            }
            boolean[] seen = new boolean[union.length];
            for (int start = 0; start < union.length; start++) {
                if (union[start] == null || seen[start] || !union[start].fluid().is(Blocks.LAVA)) {
                    continue;
                }
                List<Integer> lake = flood(union, seen, start);
                found++;
                // Built for real: lava in the real chunks on a quarter of the columns either way drew.
                int present = 0;
                for (int index : lake) {
                    int x = minX + index % TILE;
                    int z = minZ + index / TILE;
                    ChunkAccess chunk = level.getChunk(x >> 4, z >> 4);
                    int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
                    for (int y = top; y > top - 6; y--) {
                        if (chunk.getBlockState(new BlockPos(x, y, z)).is(Blocks.LAVA)) {
                            present++;
                            break;
                        }
                    }
                }
                boolean built = present * 4 >= lake.size();
                if (built) {
                    real++;
                }
                StringBuilder modes = new StringBuilder();
                for (int mode = 0; mode < 2; mode++) {
                    boolean in = false;
                    for (int index : lake) {
                        if (plans[mode] != null && plans[mode][index] != null) {
                            in = true;
                            break;
                        }
                    }
                    if (in) {
                        drawn[mode]++;
                        if (built) {
                            drawnReal[mode]++;
                        }
                    }
                    modes.append(in ? (mode == 0 ? " before" : " now") : "");
                }
                if (!built && modes.toString().contains("now")) {
                    int index = lake.get(0);
                    reasons.add(reason(level, placed, minX + index % TILE, minZ + index / TILE));
                }
                if (examples.size() < 16) {
                    int index = lake.get(0);
                    examples.add(String.format(Locale.ROOT, "  lake at %d %d: %d columns, real lava on %d%s; drawn%s",
                            minX + index % TILE, minZ + index / TILE, lake.size(), present,
                            built ? "" : " (not built)", modes));
                }
            }
        }
        report.add(String.format(Locale.ROOT, "%d tiles of %dx%d searched, %d lakes drawn either way, %d of them built for real",
                tiles, TILE, TILE, found, real));
        var registry = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        for (PlacedFeature feature : lakes.features()) {
            report.add("  " + registry.getKey(feature) + ": " + byFeature.getOrDefault(feature, 0) + " lakes in " + tiles * 16
                    + " chunks; " + feature.placement().stream().map(modifier -> modifier.getClass().getSimpleName()).toList());
        }
        String[] names = {"without the carver check", "with it"};
        for (int mode = 0; mode < 2; mode++) {
            report.add(String.format(Locale.ROOT, "  %s: %d drawn, %d real (%.0f%% of drawn), %d of %d real lakes drawn; %.2f ms per tile",
                    names[mode], drawn[mode], drawnReal[mode], drawn[mode] == 0 ? 0.0 : 100.0 * drawnReal[mode] / drawn[mode],
                    drawnReal[mode], real, nanos[mode] / 1e6 / Math.max(1, tiles)));
        }
        report.add("Carver runs that failed: " + lakes.carverFailures());
        // Lake cost per wide tile, a fresh instance per pass (no cached lakes), same tiles.
        for (int spacing : new int[]{4, 16}) {
            long[] cost = new long[2];
            for (int mode = 0; mode < 2; mode++) {
                RealLakes.checkCarvers = mode == 1;
                RealLakes fresh = new RealLakes(generator, builder.sampler(), level.getSeed(), level.registryAccess(),
                        level.dimensionType());
                Random tilesRandom = new Random(7);
                for (int n = 0; n < 12; n++) {
                    int x = Math.floorDiv(tilesRandom.nextInt(2 * RANGE) - RANGE, TILE * spacing) * TILE * spacing;
                    int z = Math.floorDiv(tilesRandom.nextInt(2 * RANGE) - RANGE, TILE * spacing) * TILE * spacing;
                    long begin = System.nanoTime();
                    fresh.plan(x, z, spacing, TILE);
                    cost[mode] += System.nanoTime() - begin;
                }
            }
            RealLakes.checkCarvers = true;
            report.add(String.format(Locale.ROOT, "Lakes of a %d-block-column tile: %.1f ms without the carver check, %.1f ms with it",
                    spacing, cost[0] / 1e6 / 12, cost[1] / 1e6 / 12));
        }
        report.addAll(examples);
        report.add("Why the real game gives up on lakes drawn now (first failing shell block, vanilla order):");
        reasons.forEach(line -> report.add("  " + line));
        return report;
    }

    /** Vanilla's shell checks of the drawn lake covering a column, against the real chunks. */
    private static String reason(ServerLevel level, List<RealLakes.Placed> placed, int x, int z) {
        for (RealLakes.Placed lake : placed) {
            BlockPos base = lake.base();
            if (x < base.getX() || x >= base.getX() + 16 || z < base.getZ() || z >= base.getZ() + 16) {
                continue;
            }
            boolean[] shape = lake.shape();
            int surface = level.getChunk(x >> 4, z >> 4).getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    for (int dy = 0; dy < 8; dy++) {
                        if (shape[(dx * 16 + dz) * 8 + dy] || !touches(shape, dx, dy, dz)) {
                            continue;
                        }
                        BlockPos pos = base.offset(dx, dy, dz);
                        BlockState state = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4).getBlockState(pos);
                        if (dy >= 4 && state.liquid() || dy < 4 && !state.isSolid()) {
                            return String.format(Locale.ROOT, "lake base %d %d %d (column %d %d, real ground %d): shell %d %d %d"
                                            + " is %s", base.getX(), base.getY(), base.getZ(), x, z, surface, dx, dy, dz,
                                    BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
                        }
                    }
                }
            }
            ChunkAccess chunk = level.getChunk(base.getX() >> 4, base.getZ() >> 4);
            int ground = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, base.getX() & 15, base.getZ() & 15);
            int world = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX() & 15, base.getZ() & 15);
            BlockState top = chunk.getBlockState(new BlockPos(base.getX(), world - 1, base.getZ()));
            return String.format(Locale.ROOT, "lake base %d %d %d: every shell block passes; at the origin column real ground"
                            + " %d, world surface %d (%s)", base.getX(), base.getY(), base.getZ(), ground, world,
                    BuiltInRegistries.BLOCK.getKey(top.getBlock()).getPath());
        }
        return "no drawn lake found over " + x + " " + z;
    }

    private static boolean touches(boolean[] shape, int x, int y, int z) {
        return x < 15 && shape[((x + 1) * 16 + z) * 8 + y]
                || x > 0 && shape[((x - 1) * 16 + z) * 8 + y]
                || z < 15 && shape[(x * 16 + z + 1) * 8 + y]
                || z > 0 && shape[(x * 16 + (z - 1)) * 8 + y]
                || y < 7 && shape[(x * 16 + z) * 8 + y + 1]
                || y > 0 && shape[(x * 16 + z) * 8 + (y - 1)];
    }

    private static List<Integer> flood(RealLakes.Lake[] plan, boolean[] seen, int start) {
        List<Integer> lake = new ArrayList<>();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        seen[start] = true;
        while (!queue.isEmpty()) {
            int index = queue.poll();
            lake.add(index);
            int x = index % TILE;
            int z = index / TILE;
            int[][] near = {{x + 1, z}, {x - 1, z}, {x, z + 1}, {x, z - 1}};
            for (int[] next : near) {
                if (next[0] < 0 || next[0] >= TILE || next[1] < 0 || next[1] >= TILE) {
                    continue;
                }
                int other = next[0] + next[1] * TILE;
                if (!seen[other] && plan[other] != null) {
                    seen[other] = true;
                    queue.add(other);
                }
            }
        }
        return lake;
    }
}
