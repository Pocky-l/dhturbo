package com.pockyl.dhturbo.dh;

import com.pockyl.dhturbo.Config;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Threads of the generator. A fork-join pool, so a tile task can split itself into bands and wait for them without
 * blocking a worker. Created on first use and kept for the whole game session (daemon threads).
 */
public final class WorkerPool {
    /** Below the render and server threads: distant terrain may wait, the game must not stutter. */
    private static final int WORKER_PRIORITY = Thread.NORM_PRIORITY - 2;

    private static volatile ForkJoinPool pool;
    private static volatile ForkJoinPool background;
    /** Tiles go through here: {@link GameLoad} says how many may run at once. */
    private static final TileGate TILES = new TileGate(task -> get().execute(task), GameLoad::tiles);
    private static final Set<Thread> WORKERS = ConcurrentHashMap.newKeySet();
    private static volatile int workerPriority = WORKER_PRIORITY;
    private static volatile boolean urgent;

    private WorkerPool() {
    }

    public static ForkJoinPool get() {
        ForkJoinPool current = pool;
        if (current == null) {
            synchronized (WorkerPool.class) {
                current = pool;
                if (current == null) {
                    current = create(Config.threadCount());
                    pool = current;
                }
            }
        }
        return current;
    }

    /** Runs tiles on the workers, as many at once as the game can bear. */
    public static Executor tiles() {
        return TILES::execute;
    }

    /** Tiles started so far. */
    static long started() {
        return TILES.started();
    }

    /** Whether tiles or exact terrain are made now. */
    static boolean working() {
        ForkJoinPool exact = background;
        return TILES.running() > 0 || exact != null && exact.getActiveThreadCount() > 0;
    }

    /** Tiles running now. */
    static int running() {
        return TILES.running();
    }

    /**
     * Whether a task may split itself across the workers. Not while the generator is held back: then the number of tiles
     * is the number of cores in use.
     */
    public static boolean split() {
        return !GameLoad.heldBack();
    }

    /** Threads for work nobody waits for (exact terrain near the player): half of the workers, lowest priority. */
    public static ForkJoinPool background() {
        ForkJoinPool current = background;
        if (current == null) {
            synchronized (WorkerPool.class) {
                current = background;
                if (current == null) {
                    current = create(Math.max(1, Config.threadCount() / 2), "DH Turbo Background-", Thread.MIN_PRIORITY);
                    background = current;
                }
            }
        }
        return current;
    }

    /**
     * While the horizon of a new place fills there is nothing to see yet, and the workers run at the normal priority of
     * Distant Horizons' own threads. Otherwise, on a busy machine, they get what everything else leaves over; the same when
     * the fill makes the game stutter.
     */
    public static void urgent(boolean filling) {
        urgent = filling;
        applyPriority();
    }

    /** Sets the workers' priority after a change of the fill or of the load. */
    static synchronized void applyPriority() {
        int priority = urgent && !GameLoad.governed() ? Thread.NORM_PRIORITY : WORKER_PRIORITY;
        if (priority == workerPriority) {
            return;
        }
        workerPriority = priority;
        for (Thread worker : WORKERS) {
            if (worker.isAlive()) {
                worker.setPriority(priority);
            } else {
                WORKERS.remove(worker);
            }
        }
    }

    private static ForkJoinPool create(int threads) {
        return create(threads, "DH Turbo Worker-", -1);
    }

    private static ForkJoinPool create(int threads, String name, int priority) {
        AtomicInteger counter = new AtomicInteger();
        return new ForkJoinPool(threads, forkJoinPool -> {
            ForkJoinWorkerThread thread = priority < 0
                    ? new TrackedWorkerThread(forkJoinPool)
                    : ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(forkJoinPool);
            thread.setName(name + counter.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(priority < 0 ? workerPriority : priority);
            return thread;
        }, null, false);
    }

    private static final class TrackedWorkerThread extends ForkJoinWorkerThread {
        TrackedWorkerThread(ForkJoinPool pool) {
            super(pool);
        }

        @Override
        protected void onStart() {
            super.onStart();
            WORKERS.add(this);
            setPriority(workerPriority);
        }

        @Override
        protected void onTermination(Throwable exception) {
            WORKERS.remove(this);
            super.onTermination(exception);
        }
    }
}
