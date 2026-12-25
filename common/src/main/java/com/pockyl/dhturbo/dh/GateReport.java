package com.pockyl.dhturbo.dh;

import com.pockyl.dhturbo.DhTurbo;
import com.seibel.distanthorizons.core.api.internal.chunkUpdating.WorldChunkUpdateManager;
import com.seibel.distanthorizons.core.generation.queues.IFullDataSourceRetrievalQueue;
import com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Developer tool: while terrain is missing, says every two seconds why Distant Horizons does not ask for it. After a fast
 * flight on DH 3.5 a hole stayed for a long time and nothing in the log said which of its conditions was closed.
 * By reflection, so that a DH version with other names costs only this line and not a hook.
 */
public final class GateReport {
    private static final long PERIOD_NANOS = 2_000_000_000L;
    private static volatile boolean broken;
    private static long last;

    private GateReport() {
    }

    public static synchronized void update(Object tree) {
        long now = System.nanoTime();
        if (broken || now - last < PERIOD_NANOS) {
            return;
        }
        try {
            int missing = ((Collection<?>) read(LodQuadTree.class, tree, "missingGenerationPosSet")).size();
            if (missing == 0) {
                return;
            }
            last = now;
            Object provider = read(LodQuadTree.class, tree, "fullDataSourceProvider");
            Method pools = LodQuadTree.class.getDeclaredMethod("threadPoolCanAcceptWorldGenTasks");
            pools.setAccessible(true);
            String queue = "none";
            if (provider instanceof GeneratedFullDataSourceProvider generated) {
                IFullDataSourceRetrievalQueue tasks = (IFullDataSourceRetrievalQueue)
                        ((AtomicReference<?>) read(GeneratedFullDataSourceProvider.class, provider, "worldGenQueueRef")).get();
                queue = (tasks == null ? "no queue" : tasks.getWaitingTaskCount() + " waiting") + ", open "
                        + generated.canQueueRetrievalNow();
            }
            DhTurbo.LOGGER.info("[gate] missing {}, asked for {}; pools open {}, chunk updates queued {}, tasks: {}; asking now {}, "
                            + "render loads waiting {}, filling {}",
                    missing, ((Collection<?>) read(LodQuadTree.class, tree, "queuedGenerationPosSet")).size(), pools.invoke(tree),
                    WorldChunkUpdateManager.INSTANCE.getTotalQueuedCount(), queue,
                    ((AtomicBoolean) read(LodQuadTree.class, tree, "queueThreadRunningRef")).get(),
                    read(LodQuadTree.class, tree, "waitingRenderLoadCount"), HorizonFill.filling());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            DhTurbo.LOGGER.warn("[gate] not available with this version of Distant Horizons: {}", e.toString());
        }
    }

    private static Object read(Class<?> owner, Object from, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(from);
    }
}
