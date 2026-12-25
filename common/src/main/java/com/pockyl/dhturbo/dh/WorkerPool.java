package com.pockyl.dhturbo.dh;

import com.pockyl.dhturbo.Config;
import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.world.TerrainSupport;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Threads of the generator. A fork-join pool, so a tile task can split itself into bands and wait for them without
 * blocking a worker. Created on first use and kept until the world is closed (daemon threads).
 */
public final class WorkerPool {
    /** Below the render and server threads: distant terrain may wait, the game must not stutter. */
    private static final int WORKER_PRIORITY = Thread.NORM_PRIORITY - 2;

    /** Starts the tiles that workers ask for, see {@link #submit}. */
    private static final ExecutorService OUTSIDE = outside();

    private static volatile Workers workers;
    private static volatile ForkJoinPool background;
    /** Tiles started by workers of worlds closed since. */
    private static volatile long startedBefore;
    private static final Set<Thread> WORKERS = ConcurrentHashMap.newKeySet();
    private static volatile int workerPriority = WORKER_PRIORITY;
    /** One broken tile is often followed by thousands: the first ones tell enough. */
    private static final int MAX_LOGGED_ERRORS = 10;
    private static final AtomicInteger LOGGED_ERRORS = new AtomicInteger();
    private static volatile boolean urgent;

    /**
     * The threads of one world. Tiles go through the gate: {@link GameLoad} says how many may run at once. Each pool has its
     * own, or tiles of a closed world that still wait would move on to the next world's threads.
     */
    private record Workers(ForkJoinPool pool, TileGate tiles) {
    }

    private WorkerPool() {
    }

    public static ForkJoinPool get() {
        return workers().pool;
    }

    private static Workers workers() {
        Workers current = workers;
        if (current == null) {
            synchronized (WorkerPool.class) {
                current = workers;
                if (current == null) {
                    ForkJoinPool pool = create(Config.threadCount());
                    current = new Workers(pool, new TileGate(task -> submit(pool, task), GameLoad::tiles));
                    workers = current;
                }
            }
        }
        return current;
    }

    /**
     * Starts a tile, never through the calling worker's own queue: a worker waiting for the bands of a structure may take tasks
     * from there, and a whole tile inside an unfinished structure asks for that structure again. What comes from outside the
     * pool waits in queues which only idle workers look into. Java 17 decides that by the calling thread (Java 19 has
     * {@code externalSubmit}), so a worker has {@link #OUTSIDE} hand its tile over.
     */
    private static void submit(ForkJoinPool pool, Runnable task) {
        ForkJoinTask<?> tile = ForkJoinTask.adapt(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                if (LOGGED_ERRORS.incrementAndGet() <= MAX_LOGGED_ERRORS) {
                    DhTurbo.LOGGER.error("A distant terrain tile failed", e);
                }
            }
        });
        if (ForkJoinTask.getPool() != pool) {
            pool.execute(tile);
            return;
        }
        // Waits for the handing over, not for the tile: the caller has to know when the pool is closed. A plain future parks
        // the worker; a completable one could let it run other tasks meanwhile.
        Future<?> handedOver = OUTSIDE.submit(() -> pool.execute(tile));
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    handedOver.get();
                    return;
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof RejectedExecutionException) {
                        throw new RejectedExecutionException(e.getCause());
                    }
                    throw new IllegalStateException(e.getCause());
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** One thread that belongs to no pool of workers; it ends when it has had nothing to do for a while. */
    private static ExecutorService outside() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "DH Turbo Tile Starter");
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY);
            return thread;
        });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /** Runs tiles on the workers, as many at once as the game can bear. */
    public static Executor tiles() {
        return task -> {
            try {
                workers().tiles.execute(task);
            } catch (RejectedExecutionException e) {
                // Closed in between: the new ones take it.
                workers().tiles.execute(task);
            }
        };
    }

    /**
     * The world is closed: the next one gets new threads. The old ones keep parts of the old world's generator in their
     * thread locals; they finish what they have and end.
     */
    public static void retire() {
        Workers old;
        ForkJoinPool oldBackground;
        synchronized (WorkerPool.class) {
            old = workers;
            oldBackground = background;
            if (old != null) {
                startedBefore += old.tiles.started();
            }
            workers = null;
            background = null;
        }
        if (oldBackground != null) {
            oldBackground.shutdown();
        }
        if (old == null) {
            return;
        }
        old.pool.shutdown();
        // Its last tiles may put biomes of the old world back into the caches.
        Thread cleaner = new Thread(() -> {
            try {
                if (old.pool.awaitTermination(1, TimeUnit.MINUTES)) {
                    TerrainSupport.forgetWorld();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "DH Turbo Cleaner");
        cleaner.setDaemon(true);
        cleaner.start();
    }

    /** Runs a task on the workers, on the new ones if the old were closed in between. */
    public static void execute(Runnable task) {
        try {
            get().execute(task);
        } catch (RejectedExecutionException e) {
            get().execute(task);
        }
    }

    /** Tiles started so far. */
    static long started() {
        Workers current = workers;
        return startedBefore + (current == null ? 0 : current.tiles.started());
    }

    /** Whether tiles or exact terrain are made now. */
    static boolean working() {
        ForkJoinPool exact = background;
        return running() > 0 || exact != null && exact.getActiveThreadCount() > 0;
    }

    /** Tiles running now. */
    static int running() {
        Workers current = workers;
        return current == null ? 0 : current.tiles.running();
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
