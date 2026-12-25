package com.pockyl.dhturbo.dh;

import com.pockyl.dhturbo.Config;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Horizon first: on ground nobody has seen yet, Distant Horizons is told to want everything a level coarser than it
 * would, so few tiles cover the whole view within seconds, and the wish comes down one level at a time as tiles arrive. A
 * tile costs about the same at every detail level, so the coarsest ones buy the most land, and because each pass halves the
 * column width everywhere at once, the near ground sharpens first. Each section replaces its parent, four at a time
 * ({@code LodQuadTreeMixin} keeps the parent until all four have terrain).
 * <p>
 * No DH classes here: the mixin passes in what it reads from the tree, so this also loads without DH.
 */
public final class HorizonFill {
    /** The widest view is covered by about this many tiles per side at the coarsest level. */
    private static final int TILES_PER_SIDE = 6;
    /** Width of a tile in blocks at detail level 0. */
    private static final int TILE_WIDTH = 64;
    /**
     * A preview is this many levels coarser than the section it stands in for, so its columns are twice as wide. Starting 5
     * levels coarser put 32-block columns right next to the player, 2 levels still 4-block cubes: huge blocks that spoiled
     * the first look. One level covers the view as soon. It has to be the same everywhere: DH's tree update throws when the
     * wanted level changes by more than one from a section to its child, and then nothing moves any more.
     */
    private static final int MAX_PREVIEW_SHIFT = 1;
    /** A section that covers for missing finer ones while the player flies may be this much coarser far away. */
    private static final int MAX_COVER_SHIFT = 2;
    /** Sections still missing when the next pass may start, so the workers never run dry between passes. */
    private static final int SECTIONS_IN_FLIGHT = 8;
    /** A pass gets this long at least: new sections have to reach the tree first. */
    private static final long PASS_SETTLE_NANOS = 100_000_000L;
    /** A pass that does not finish (generation paused, a level nobody can draw) is left after this long. */
    private static final long PASS_GIVE_UP_NANOS = 20_000_000_000L;
    /** The same for the last pass, which holds most of the tiles. */
    private static final long LAST_PASS_GIVE_UP_NANOS = 180_000_000_000L;

    /**
     * Uploads get one part in this many of the render thread's time. A share, not a fixed time per pass: a
     * section takes several uploads, so at few frames a second a fixed time would hold the view back, and with a shader
     * pack's shadows there are two passes per frame.
     */
    private static final int UPLOAD_SHARE = 5;
    private static final long LEAST_UPLOAD_NANOS = 500_000L;
    private static final long MOST_UPLOAD_NANOS = 4_000_000L;
    /** Distant Horizons empties its queue with a budget this long when nothing was drawn for a second: nobody sees that. */
    private static final long UNSEEN_UPLOAD_NANOS = 100_000_000L;

    /** The centre of attention lies this share of the view's width ahead of the player. */
    private static final double AHEAD_SHARE = 1.0 / 8;

    private static volatile int aheadX;
    private static volatile int aheadZ;
    private static final Set<String> GENERATED = ConcurrentHashMap.newKeySet();
    /** Sections wanted coarser than DH wants them: their tiles are replaced within seconds. */
    private static final Set<Long> PREVIEWS = ConcurrentHashMap.newKeySet();
    private static final Set<Fill> FILLS = ConcurrentHashMap.newKeySet();
    /**
     * A tree that was not updated for this long is not in use: after a change of dimension Distant Horizons keeps the old one
     * for half a minute without updating it.
     */
    private static final long ASLEEP_NANOS = 2_000_000_000L;
    /** The rush of loading after the player came somewhere lasts about this long. */
    private static final long ARRIVAL_NANOS = 15_000_000_000L;
    private static volatile long arrived;
    private static volatile boolean everArrived;
    /** Fills begun so far. */
    private static volatile int begun;
    /** When uploads last got their time; render thread only. */
    private static long lastUploads;

    private HorizonFill() {
    }

    /** DH Turbo answers this dimension's requests; the name is DH's. */
    public static void generates(String dimensionName) {
        GENERATED.add(dimensionName);
    }

    /** DH's own generator answers this dimension; it cannot draw coarse sections straight away. */
    public static void leftToDh(String dimensionName) {
        GENERATED.remove(dimensionName);
    }

    /** Whether a tree of this dimension should start coarse. */
    public static boolean applies(String dimensionName) {
        return Config.turbo() && GENERATED.contains(dimensionName)
                && !Config.EXCLUDED_DIMENSIONS.get().contains(dimensionName);
    }

    /** The detail level the view starts at, for a view of this many blocks across. */
    public static byte firstLevel(int viewDiameter) {
        int level = 0;
        while ((TILE_WIDTH << level) * TILES_PER_SIDE < viewDiameter) {
            level++;
        }
        return (byte) level;
    }

    /** How many levels coarser than DH's wish the first pass wants its sections, for a fill whose coarsest level is this. */
    public static int firstShift(int firstLevel) {
        return Math.min(firstLevel, MAX_PREVIEW_SHIFT);
    }

    /**
     * The coarsest level that may stand in where DH wants this one. Next to the player, where DH wants single blocks, that is
     * 2-block columns: 4-block cubes at one's feet are the first thing one sees.
     */
    public static int coarsest(int wished) {
        return wished + Math.min(MAX_COVER_SHIFT, wished + 1);
    }

    /**
     * Whether the current pass is through: nearly all sections it wants have their terrain on screen. Right after a teleport the
     * tree has a handful of sections, none of them ready: that is no finished pass.
     */
    public static boolean passDone(long passStart, boolean last, int wanted, int ready) {
        long age = System.nanoTime() - passStart;
        return age >= (last ? LAST_PASS_GIVE_UP_NANOS : PASS_GIVE_UP_NANOS)
                || age >= PASS_SETTLE_NANOS && wanted > 0 && wanted - ready <= SECTIONS_IN_FLIGHT && 2 * ready >= wanted;
    }

    /**
     * While the view fills, tiles are ordered from a point ahead of the player, so what the player looks at sharpens first;
     * everything else is already on screen, a pass or two coarser.
     *
     * @param yaw the player's yaw in degrees
     */
    public static void look(float yaw, int viewDiameter) {
        double radians = Math.toRadians(yaw);
        aheadX = (int) (-Math.sin(radians) * viewDiameter * AHEAD_SHARE);
        aheadZ = (int) (Math.cos(radians) * viewDiameter * AHEAD_SHARE);
    }

    /** Offset of the point tiles are ordered from, in blocks; 0 unless a view is filling. */
    public static int aheadX() {
        return aheadX;
    }

    public static int aheadZ() {
        return aheadZ;
    }

    /** This section is only wanted until a finer pass replaces it. */
    public static void markPreview(long sectionPos) {
        PREVIEWS.add(sectionPos);
    }

    /** Whether the tile asked for now is such a section. */
    public static boolean takePreview(long sectionPos) {
        return PREVIEWS.remove(sectionPos);
    }

    /** From here on DH gets what it wants: nothing marked so far is a preview any more. */
    private static void previewsOver() {
        PREVIEWS.clear();
    }

    /** The hooks into DH switched themselves off: nothing will report the end of a fill. */
    public static void abandon() {
        FILLS.clear();
        over();
    }

    private static void over() {
        PREVIEWS.clear();
        aheadX = 0;
        aheadZ = 0;
        WorkerPool.urgent(false);
    }

    /** One tree on its way to full detail. */
    public static final class Fill {
        private volatile long updated = System.nanoTime();
        private volatile boolean covered;

        private Fill() {
        }

        /** The tree was updated and is still filling. */
        public void update() {
            updated = System.nanoTime();
        }

        /** The whole view is on screen and only gets finer. */
        public void covered() {
            covered = true;
            previewsOver();
        }

        /** The tree reached full detail, starts over or is gone. */
        public void end() {
            FILLS.remove(this);
            if (!filling()) {
                over();
            }
        }

        private boolean awake() {
            return System.nanoTime() - updated < ASLEEP_NANOS;
        }
    }

    /** A tree started filling. */
    public static Fill start() {
        Fill fill = new Fill();
        FILLS.add(fill);
        begun++;
        WorkerPool.urgent(true);
        return fill;
    }

    static int begun() {
        return begun;
    }

    /** Whether any tree is filling: requests then go on even while DH's loaders are busy. */
    public static boolean filling() {
        for (Fill fill : FILLS) {
            if (fill.awake()) {
                return true;
            }
        }
        return false;
    }

    /** Whether the view is covered and only gets finer: nobody waits for that, so the game's smoothness comes first. */
    public static boolean sharpening() {
        boolean any = false;
        for (Fill fill : FILLS) {
            if (fill.awake()) {
                if (!fill.covered) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    /** The player entered a world or dimension, or was teleported. Known ground does not fill, but it is loaded all at once. */
    public static void arrived() {
        arrived = System.nanoTime();
        everArrived = true;
    }

    /** Whether distant terrain is being loaded or generated in bulk while the game has chunks of its own to load. */
    public static boolean rush() {
        return everArrived && System.nanoTime() - arrived < ARRIVAL_NANOS || filling();
    }

    /** Threads Distant Horizons may use now, of what the player set: two thirds during the rush. */
    public static int dhThreads(int set) {
        return set > 2 && rush() && Config.turbo() ? Math.max(2, set * 2 / 3) : set;
    }

    /** The time uploads may take now, of what Distant Horizons would take. Called once per pass, on the render thread. */
    public static long uploadNanos(long wished) {
        long now = System.nanoTime();
        long since = now - lastUploads;
        lastUploads = now;
        return Config.turbo() ? uploadShare(wished, since) : wished;
    }

    /** @param since nanoseconds since uploads last had their turn */
    public static long uploadShare(long wished, long since) {
        if (wished >= UNSEEN_UPLOAD_NANOS) {
            return wished;
        }
        return Math.min(wished, Math.max(LEAST_UPLOAD_NANOS, Math.min(MOST_UPLOAD_NANOS, since / UPLOAD_SHARE)));
    }
}
