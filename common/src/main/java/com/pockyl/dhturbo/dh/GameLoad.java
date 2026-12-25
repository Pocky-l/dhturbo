package com.pockyl.dhturbo.dh;

import com.sun.management.GcInfo;
import net.minecraft.server.MinecraftServer;

import com.pockyl.dhturbo.Config;
import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.platform.Platform;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Measures how the game runs while distant terrain is generated and keeps the generator's share of the PC bearable: frame
 * times (client), tick times (server) and memory go in, the number of workers that may run comes out
 * ({@link LoadGovernor}, {@link HeapPressure}). Measured only while tiles are made, by the workers themselves: they look at
 * the clock between two pieces of work. No Distant Horizons or client classes here.
 */
public final class GameLoad {
    private static final long PERIOD_NANOS = 250_000_000L;
    /** A period this long had no tiles in it: running ones look at the clock more often. */
    private static final long IDLE_NANOS = 1_500_000_000L;
    private static final long HEAP_PERIOD_NANOS = 1_000_000_000L;
    /** Dropping what is kept for later helps once; it fills again by being needed. */
    private static final long DROP_INTERVAL_NANOS = 30_000_000_000L;
    /** Ticks over 50 ms slow the world down. */
    private static final double GOOD_TICK_MILLIS = 45;
    /** A period with fewer frames than this is no measurement. */
    private static final int MIN_FRAMES = 2;

    private static final LoadGovernor GOVERNOR = new LoadGovernor(Config.threadCount());
    private static final LoadGovernor.Signal FRAME = GOVERNOR.signal(FrameClock.GOOD_MILLIS);
    private static final LoadGovernor.Signal TICK = GOVERNOR.signal(GOOD_TICK_MILLIS);
    /** A number of threads set by the player is what they get. */
    private static final boolean AUTOMATIC = Config.THREADS.get() == 0;
    private static final HeapPressure HEAP = new HeapPressure();
    private static final Set<Keeper> KEEPERS = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final AtomicBoolean CHECKING = new AtomicBoolean();

    private static volatile long nextCheck;
    private static volatile HeapPressure.Level heap = HeapPressure.Level.NONE;
    private static FrameClock.Frames periodFrames = FrameClock.frames();
    private static long periodStart;
    private static long periodTiles;
    private static int fills;
    /** Set when this JVM does not tell what its collectors do. */
    private static boolean heapUnknown;
    private static long heapChecked;
    private static long collectionMillis;
    private static long dropped;

    private GameLoad() {
    }

    /** Something kept for later that can be made again. */
    public interface Keeper {
        void dropKept();
    }

    /** Memory of this object may be asked back; it is forgotten with the object. */
    public static void keeps(Keeper keeper) {
        KEEPERS.add(keeper);
    }

    /** Tiles that may run now. */
    public static int tiles() {
        check();
        int limit = Math.min(GOVERNOR.limit(), cap());
        return switch (heap) {
            case NONE -> limit;
            case TIGHT -> Math.max(1, Math.min(limit, GOVERNOR.max() / 2));
            case CRITICAL -> 1;
        };
    }

    /** The governor only sees a load that lasts. With all workers busy the game has no core to spare for its own bursts. */
    private static int cap() {
        return AUTOMATIC && HorizonFill.sharpening() ? Math.max(2, GOVERNOR.max() / 2) : GOVERNOR.max();
    }

    /** Tiles Distant Horizons may have under way, waiting ones included: each holds memory. */
    public static int tilesInFlight(int unlimited) {
        int tiles = tiles();
        return tiles >= GOVERNOR.max() ? unlimited : Math.min(unlimited, tiles + 1);
    }

    /** Whether the generator holds itself back now. Then every tile stays on one worker, so the limit is one of cores. */
    public static boolean heldBack() {
        return tiles() < GOVERNOR.max();
    }

    /** Whether frames or ticks suffer, so that the workers stay behind the game's own threads. */
    static boolean governed() {
        return !GOVERNOR.unrestrained();
    }

    /** Whether memory is short: no work that nobody waits for. */
    public static boolean memoryShort() {
        check();
        return heap != HeapPressure.Level.NONE;
    }

    /** For the F3 line, empty while all workers may run. */
    static String status() {
        int tiles = tiles();
        if (tiles >= GOVERNOR.max()) {
            return "";
        }
        return ", held back to " + tiles + " of " + GOVERNOR.max() + " workers"
                + (heap != HeapPressure.Level.NONE ? " (memory is short)" : "");
    }

    private static void check() {
        long now = System.nanoTime();
        if (now - nextCheck < 0 || !CHECKING.compareAndSet(false, true)) {
            return;
        }
        try {
            nextCheck = now + PERIOD_NANOS;
            boolean governed = governed();
            if (!heapUnknown && now - heapChecked >= HEAP_PERIOD_NANOS) {
                try {
                    checkHeap(now);
                } catch (RuntimeException | LinkageError e) {
                    heapUnknown = true;
                    heap = HeapPressure.Level.NONE;
                    DhTurbo.LOGGER.warn("Cannot tell how much memory is in use; distant terrain is generated without regard to it", e);
                }
            }
            if (AUTOMATIC) {
                checkLoad(now);
            }
            if (governed != governed()) {
                WorkerPool.applyPriority();
            }
        } finally {
            CHECKING.set(false);
        }
    }

    private static void checkLoad(long now) {
        FrameClock.Frames current = FrameClock.frames();
        long length = now - periodStart;
        FrameClock.Frames start = periodFrames;
        int before = GOVERNOR.limit();
        boolean unrestrained = GOVERNOR.unrestrained();
        // Tiles that started before the limit fell are still running: this period is a mixture, the next one counts.
        boolean mixed = WorkerPool.running() > before;
        periodStart = now;
        periodFrames = current;
        long tiles = WorkerPool.started();
        boolean idle = tiles == periodTiles && !WorkerPool.working();
        periodTiles = tiles;
        if (mixed) {
            return;
        }
        long count = current.count() - start.count();
        if (current.free() > start.free()) {
            GOVERNOR.release();
            return;
        }
        double millis = current.millis() - start.millis();
        // The length of the frame a moment falls into, on average: one long frame counts for as long as it is felt.
        FRAME.measured(count >= MIN_FRAMES && millis > 0 ? (current.squares() - start.squares()) / millis : Double.NaN);
        FRAME.good(current.good());
        MinecraftServer server = Platform.INSTANCE.currentServer();
        TICK.measured(server != null && server.isRunning() ? server.getCurrentSmoothedTickTime() : Double.NaN);
        if (length > IDLE_NANOS || idle && unrestrained) {
            GOVERNOR.idle();
            return;
        }
        GOVERNOR.cap(cap());
        if (fills != HorizonFill.begun()) {
            fills = HorizonFill.begun();
            GOVERNOR.forgetTrust();
        }
        GOVERNOR.update();
        if (DhTurbo.DEBUG && (GOVERNOR.limit() != before || GOVERNOR.unrestrained() != unrestrained)) {
            DhTurbo.LOGGER.info("[load] {} -> {} of {} workers{}: {}", before, GOVERNOR.limit(), GOVERNOR.max(),
                    GOVERNOR.unrestrained() ? "" : " behind the game", GOVERNOR);
        }
    }

    private static void checkHeap(long now) {
        double share = 0;
        long newest = -1;
        long millis = 0;
        long max = Runtime.getRuntime().maxMemory();
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            String name = collector.getName();
            // Collectors that work beside the game do not stop it: only pauses count as time.
            if (!name.contains("Concurrent") && !name.contains("Cycles")) {
                millis += Math.max(0, collector.getCollectionTime());
            }
            if (collector instanceof com.sun.management.GarbageCollectorMXBean detailed) {
                GcInfo last = detailed.getLastGcInfo();
                if (last != null && last.getEndTime() > newest) {
                    newest = last.getEndTime();
                    share = usedHeap(last) / (double) max;
                }
            }
        }
        double time = heapChecked == 0 ? 0 : (millis - collectionMillis) * 1e6 / (now - heapChecked);
        collectionMillis = millis;
        heapChecked = now;
        HeapPressure.Level level = HEAP.update(share, time, now);
        if (level != heap) {
            heap = level;
            if (DhTurbo.DEBUG) {
                DhTurbo.LOGGER.info("[load] memory {}: {}% of the heap in use after collecting, {}% of the time collecting",
                        level, Math.round(share * 100), Math.round(time * 100));
            }
        }
        if (level == HeapPressure.Level.CRITICAL && (dropped == 0 || now - dropped >= DROP_INTERVAL_NANOS)) {
            dropped = now;
            synchronized (KEEPERS) {
                KEEPERS.forEach(Keeper::dropKept);
            }
        }
    }

    /** Heap in use after a collection: the pools outside the heap (classes, compiled code) are not limited by its size. */
    private static long usedHeap(GcInfo collection) {
        long used = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                MemoryUsage usage = collection.getMemoryUsageAfterGc().get(pool.getName());
                used += usage == null ? 0 : usage.getUsed();
            }
        }
        return used;
    }
}
