package com.pockyl.dhturbo.compare;

import com.pockyl.dhturbo.dh.DhIntegration;
import com.pockyl.dhturbo.world.version.WorldgenApi;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.util.RenderDataPointReducingList;
import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Reads the columns Distant Horizons stored around the nearest structure of a kind and reduces them to the layer counts
 * of its quality settings, with its own code: counts the columns whose widest stretch of open air got filled. Colours
 * need a client, so see-through blocks get opacities of their own here (Distant Horizons keeps 16
 * steps of opacity).
 */
final class FloatingCheck {
    private static final int[] LAYERS = {16, 12, 8, 6, 4, 3, 2};
    private static final int REACH = 24;
    /** A stretch of open air this high under something counts as floating. */
    private static final int MIN_GAP = 40;
    /** Distant Horizons' default cave culling height. */
    private static final int CAVES_BELOW = 60;
    private static final int RANDOM_COLUMNS = 200_000;
    private static final long SETTLE_MILLIS = 15_000;

    private record Run(int bottom, int top, int alpha, int light, String name) {
    }

    private FloatingCheck() {
    }

    static String run(MinecraftServer server, String id) throws Exception {
        ServerLevel level = server.overworld();
        IDhApiLevelWrapper wrapper = DhIntegration.levelWrapper(level);
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, ResourceLocation.parse(id)));
        var nearest = server.submit(() -> level.getChunkSource().getGenerator()
                .findNearestMapStructure(level, HolderSet.direct(holder), new BlockPos(0, 64, 0), 100, false)).join();
        if (nearest == null) {
            return "no " + id + " nearby";
        }
        BlockPos at = nearest.getFirst();
        DhIntegration.refineNow(level, Math.floorDiv(at.getX() >> 4, 8), Math.floorDiv(at.getZ() >> 4, 8));
        Thread.sleep(SETTLE_MILLIS);

        List<List<Run>> columns = new ArrayList<>();
        var cache = DhApi.Delayed.terrainRepo.createSoftCache();
        for (int x = at.getX() - REACH; x <= at.getX() + REACH; x++) {
            for (int z = at.getZ() - REACH; z <= at.getZ() + REACH; z++) {
                DhApiResult<DhApiTerrainDataPoint[]> stored = DhApi.Delayed.terrainRepo.getColumnDataAtBlockPos(wrapper, x, z, cache);
                if (stored.success && stored.payload != null) {
                    List<Run> column = runs(stored.payload);
                    if (gap(column) != null) {
                        columns.add(column);
                    }
                }
            }
        }
        StringBuilder text = new StringBuilder(id + " at " + at.toShortString() + ": " + columns.size() + " columns under it, the fullest "
                + columns.stream().max(Comparator.comparingInt(List::size)).orElse(null));
        for (int layers : LAYERS) {
            int filled = 0;
            List<Run> example = null;
            for (List<Run> column : columns) {
                if (filled(column, layers, level.getMinBuildHeight())) {
                    filled++;
                    example = column;
                }
            }
            text.append(String.format(Locale.ROOT, "%n  reduced to %d layers: open air filled in %d columns%s", layers, filled,
                    example == null ? "" : ", such as " + example));
        }
        return text.append(System.lineSeparator()).append(randomColumns()).toString();
    }

    /** Reduces random columns and counts the results that are no proper column or lost their top, bottom or open air. */
    private static String randomColumns() {
        Random random = new Random(1);
        int broken = 0;
        int filled = 0;
        for (int i = 0; i < RANDOM_COLUMNS; i++) {
            List<Run> column = new ArrayList<>();
            int y = 0;
            int count = 2 + random.nextInt(20);
            for (int layer = 0; layer < count; layer++) {
                y += random.nextInt(3) == 0 ? 1 + random.nextInt(random.nextInt(4) == 0 ? 60 : 6) : 0;
                int top = y + 1 + random.nextInt(random.nextInt(4) == 0 ? 30 : 3);
                column.add(new Run(y, top, 255 - 48 * random.nextInt(4), 0, ""));
                y = top;
            }
            int layers = 2 + random.nextInt(8);
            LongArrayList reduced = reduce(column, layers, 0);
            reduced.removeIf(point -> !RenderDataPointReducingList.isDataVisible(point));
            boolean proper = !reduced.isEmpty() && RenderDataPointUtil.getYMax(reduced.getLong(0)) == y
                    && RenderDataPointUtil.getYMin(reduced.getLong(reduced.size() - 1)) == column.get(0).bottom;
            for (int at = 1; at < reduced.size(); at++) {
                proper &= RenderDataPointUtil.getYMin(reduced.getLong(at - 1)) >= RenderDataPointUtil.getYMax(reduced.getLong(at));
            }
            broken += proper ? 0 : 1;
            int[] gap = gap(column);
            filled += gap != null && covers(reduced, (gap[0] + gap[1]) / 2) ? 1 : 0;
        }
        return String.format(Locale.ROOT, "  %d random columns: %d broken, high open air filled in %d", RANDOM_COLUMNS, broken, filled);
    }

    /** The visible layers of a stored column, bottom to top. */
    private static List<Run> runs(DhApiTerrainDataPoint[] points) {
        List<Run> runs = new ArrayList<>();
        for (DhApiTerrainDataPoint point : points) {
            if (point == null || point.blockStateWrapper.isAir()
                    || !(point.blockStateWrapper.getWrappedMcObject() instanceof BlockState state)) {
                continue;
            }
            int number = BuiltInRegistries.BLOCK.getId(state.getBlock());
            runs.add(new Run(point.bottomYBlockPos, point.topYBlockPos, WorldgenApi.lightBlock(state) >= 15 ? 255 : 96 + number % 9 * 16,
                    point.skyLightLevel, BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath()));
        }
        runs.sort((a, b) -> Integer.compare(a.bottom, b.bottom));
        // The renderer fills caves: everything below the first layer from the top that ends under the sea is one layer.
        for (int i = runs.size() - 1; i > 0; i--) {
            Run run = runs.get(i);
            if (run.top <= CAVES_BELOW && run.alpha == 255) {
                runs.set(i, new Run(runs.get(0).bottom, run.top, 255, run.light, run.name));
                runs.subList(0, i).clear();
                break;
            }
        }
        return runs;
    }

    /** The widest open air between two layers, or null when it is not high enough to float. */
    private static int[] gap(List<Run> column) {
        int[] widest = null;
        for (int i = 1; i < column.size(); i++) {
            int from = column.get(i - 1).top;
            int to = column.get(i).bottom;
            if (to - from >= MIN_GAP && (widest == null || to - from > widest[1] - widest[0])) {
                widest = new int[]{from, to};
            }
        }
        return widest;
    }

    private static boolean filled(List<Run> column, int layers, int minY) {
        int[] gap = gap(column);
        return covers(reduce(column, layers, minY), (gap[0] + gap[1]) / 2 - minY);
    }

    private static boolean covers(LongArrayList reduced, int y) {
        return reduced.longStream().anyMatch(point -> RenderDataPointReducingList.isDataVisible(point)
                && RenderDataPointUtil.getYMin(point) <= y && RenderDataPointUtil.getYMax(point) > y);
    }

    private static LongArrayList reduce(List<Run> column, int layers, int minY) {
        LongArrayList full = new LongArrayList();
        // Distant Horizons keeps columns top to bottom.
        for (int i = column.size() - 1; i >= 0; i--) {
            Run run = column.get(i);
            full.add(RenderDataPointUtil.createDataPoint(run.alpha, 90, 90, 90, run.top - minY, run.bottom - minY, run.light, 0, 1));
        }
        LongArrayList reduced = new LongArrayList(new long[layers]);
        ColumnRenderView from = ColumnRenderView.getPooled(full, new LongArrayList(new long[1]), full.size(), 0, 0, full.size());
        ColumnRenderView to = ColumnRenderView.getPooled(reduced, new LongArrayList(new long[1]), layers, 0, 0, layers);
        try (RenderDataPointReducingList reducer = new RenderDataPointReducingList()) {
            to.changeVerticalSizeFrom(from, reducer, point -> false);
        }
        return reduced;
    }
}
