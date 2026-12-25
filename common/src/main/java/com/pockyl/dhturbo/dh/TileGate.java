package com.pockyl.dhturbo.dh;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.IntSupplier;

/**
 * Lets only so many tiles run at once. A tile over the limit does not wait on its worker, which would take the worker from
 * the parts of running tiles and could block the pool: it is put aside and started again by the next tile that ends.
 * At least one tile runs whenever one is waiting.
 */
public final class TileGate {
    private final Executor workers;
    private final IntSupplier limit;
    private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
    private int running;
    private long started;

    public TileGate(Executor workers, IntSupplier limit) {
        this.workers = workers;
        this.limit = limit;
    }

    public void execute(Runnable tile) {
        workers.execute(() -> enter(tile));
    }

    /** Tiles started so far. */
    public synchronized long started() {
        return started;
    }

    /** Tiles running now. */
    public synchronized int running() {
        return running;
    }

    private void enter(Runnable tile) {
        int allowed = Math.max(1, limit.getAsInt());
        synchronized (this) {
            // First come, first served: Distant Horizons asked for the more important tile first.
            waiting.add(tile);
            if (running >= allowed) {
                return;
            }
            running++;
        }
        run();
    }

    /** Runs one waiting tile; this thread counts as running. Once the workers are closed it also runs what is left. */
    private void run() {
        RuntimeException failed = null;
        int here = 1;
        while (here > 0) {
            Runnable tile;
            synchronized (this) {
                tile = waiting.poll();
                if (tile == null) {
                    running -= here;
                    break;
                }
                started++;
            }
            try {
                tile.run();
            } catch (RuntimeException e) {
                failed = e;
            } finally {
                here += startOthers() - 1;
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    /** A tile ended. @return how many of the tiles to start now the workers refused, because they were closed */
    private int startOthers() {
        int allowed = Math.max(1, limit.getAsInt());
        int start;
        synchronized (this) {
            running--;
            start = Math.max(0, Math.min(waiting.size(), allowed - running));
            running += start;
        }
        int refused = 0;
        for (int i = 0; i < start; i++) {
            try {
                workers.execute(this::run);
            } catch (RejectedExecutionException e) {
                refused++;
            }
        }
        return refused;
    }
}
