package com.pockyl.dhturbo.terrain;

import com.pockyl.dhturbo.surface.SurfaceSampler;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

/**
 * Optional OpenCL {@link TerrainBackend} that delegates batched sparse terrain sampling to
 * SuperChunk's {@code SparseTerrainSampler} via reflection (zero mandatory dependency),
 * automatically falling back to {@link CpuTerrainBackend} when unavailable or unsupported.
 */
public final class OpenCLTerrainBackend implements TerrainBackend {
    private static final BackendCapabilities CAPS = BackendCapabilities.openCl(false);
    private final CpuTerrainBackend cpuFallback;
    private final SurfaceSampler sampler;

    private static final boolean BRIDGE_AVAILABLE;
    private static final Constructor<?> REQ_CTOR;
    private static final Method SAMPLE_METHOD;
    private static final Method HEIGHTS_METHOD;
    private static final Method FROM_GPU_METHOD;

    static {
        boolean ok = false;
        Constructor<?> reqCtor = null;
        Method sampleM = null;
        Method heightsM = null;
        Method fromGpuM = null;
        try {
            Class<?> reqCls = Class.forName("dev.superchunk.api.sparse.SparseSampleRequest");
            Class<?> resCls = Class.forName("dev.superchunk.api.sparse.SparseSampleResult");
            Class<?> samplerCls = Class.forName("dev.superchunk.api.sparse.SparseTerrainSampler");
            reqCtor = reqCls.getConstructor(
                    int.class, int.class, int.class, int.class, int.class,
                    int.class, int.class, int.class, int.class, DensityFunction.class
            );
            sampleM = samplerCls.getMethod("sampleColumns", reqCls);
            heightsM = resCls.getMethod("heights");
            fromGpuM = resCls.getMethod("fromGpu");
            ok = true;
        } catch (Throwable ignored) {
        }
        BRIDGE_AVAILABLE = ok;
        REQ_CTOR = reqCtor;
        SAMPLE_METHOD = sampleM;
        HEIGHTS_METHOD = heightsM;
        FROM_GPU_METHOD = fromGpuM;
    }

    public OpenCLTerrainBackend(SurfaceSampler sampler) {
        this.sampler = sampler;
        this.cpuFallback = new CpuTerrainBackend(sampler);
    }

    public static boolean isBridgeAvailable() {
        return BRIDGE_AVAILABLE;
    }

    @Override
    @SuppressWarnings("unchecked")
    public CompletableFuture<TerrainSamples> sample(TerrainRequest request) {
        if (!BRIDGE_AVAILABLE || request.includeMultipleSurfaces()) {
            return cpuFallback.sample(request);
        }
        try {
            DensityFunction df = sampler.randomState().router().finalDensity();
            Object scReq = REQ_CTOR.newInstance(
                    request.minX(), request.minZ(), request.spacing(),
                    request.width(), request.height(),
                    sampler.minY(), sampler.maxY(), sampler.cellHeight(), sampler.seaLevel(), df
            );
            Object scRes = SAMPLE_METHOD.invoke(null, scReq);
            boolean fromGpu = (boolean) FROM_GPU_METHOD.invoke(scRes);
            if (!fromGpu) {
                return cpuFallback.sample(request);
            }
            int[] heights = (int[]) HEIGHTS_METHOD.invoke(scRes);
            Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder<?>[request.columnCount()];
            for (int gz = 0; gz < request.height(); gz++) {
                int bz = request.minZ() + gz * request.spacing();
                for (int gx = 0; gx < request.width(); gx++) {
                    int bx = request.minX() + gx * request.spacing();
                    int idx = gz * request.width() + gx;
                    biomes[idx] = sampler.biome(bx, Math.max(sampler.minY(), heights[idx] - 1), bz);
                }
            }
            return CompletableFuture.completedFuture(new TerrainSamples(
                    request.minX(), request.minZ(), request.spacing(),
                    request.width(), request.height(), heights, null, biomes, null, true
            ));
        } catch (Throwable t) {
            return cpuFallback.sample(request);
        }
    }

    @Override
    public BackendCapabilities capabilities() {
        return BRIDGE_AVAILABLE ? CAPS : cpuFallback.capabilities();
    }

    @Override
    public int sampleHeight(int blockX, int blockZ, int hintY) {
        return cpuFallback.sampleHeight(blockX, blockZ, hintY);
    }

    @Override
    public Holder<Biome> sampleBiome(int blockX, int blockY, int blockZ) {
        return cpuFallback.sampleBiome(blockX, blockY, blockZ);
    }

    @Override
    public int minY() { return cpuFallback.minY(); }

    @Override
    public int maxY() { return cpuFallback.maxY(); }

    @Override
    public int seaLevel() { return cpuFallback.seaLevel(); }
}
