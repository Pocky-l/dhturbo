package com.pockyl.dhturbo.dh;

/**
 * How short of memory the game is, from what is left in use after the last garbage collection and from the time collecting
 * takes. Tiles under way and cached structures are memory this mod can give back; without that, a small heap ends in
 * collections one after another, which look like lag, and in Distant Horizons' warning about insufficient memory.
 */
public final class HeapPressure {
    public enum Level {
        /** Memory is no concern. */
        NONE,
        /** Fewer tiles at a time. */
        TIGHT,
        /** One tile at a time, and nothing kept for later. */
        CRITICAL
    }

    private static final double TIGHT_USE = 0.85;
    private static final double CRITICAL_USE = 0.93;
    private static final double TIGHT_TIME = 0.15;
    private static final double CRITICAL_TIME = 0.35;
    /** A level is kept this long after its last sign: one good collection does not make the heap larger. */
    private static final long KEEP_NANOS = 5_000_000_000L;

    private Level level = Level.NONE;
    private long since;

    /**
     * @param usedShare share of the largest possible heap in use after the last collection, 0 when unknown
     * @param timeShare share of the time since the last call the game stood still for collections
     */
    public Level update(double usedShare, double timeShare, long nanoTime) {
        Level now = usedShare >= CRITICAL_USE || timeShare >= CRITICAL_TIME ? Level.CRITICAL
                : usedShare >= TIGHT_USE || timeShare >= TIGHT_TIME ? Level.TIGHT : Level.NONE;
        if (now.compareTo(level) >= 0 || nanoTime - since >= KEEP_NANOS) {
            level = now;
            since = nanoTime;
        }
        return level;
    }
}
