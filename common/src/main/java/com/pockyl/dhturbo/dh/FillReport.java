package com.pockyl.dhturbo.dh;

import com.pockyl.dhturbo.DhTurbo;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;

/**
 * Developer tool: what the long frames were spent on while a view fills, one log line every few seconds. Only with
 * {@link DhTurbo#DEBUG}. Render thread only.
 */
public final class FillReport {
    private static final long PERIOD_NANOS = 3_000_000_000L;
    /** Goes on this long after a fill, to show the same place without one. */
    private static final long AFTER_NANOS = 10_000_000_000L;
    private static final double LONG_MILLIS = 33;

    private static final List<GarbageCollectorMXBean> COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans().stream()
            .filter(collector -> !collector.getName().contains("Cycles")).toList();

    private static long lastFrame;
    private static long lastFilling;
    private static boolean filledBefore;
    private static long periodStart;
    private static long collected;
    private static long uploadStart;
    private static double frameUploads;
    private static int frames;
    private static double millis;
    private static double worst;
    private static int longFrames;
    private static int longCollecting;
    private static int longUploading;
    private static long collecting;
    private static double uploads;
    private static double longestUpload;
    private static int passes;

    private FillReport() {
    }

    public static void uploadsBegin() {
        uploadStart = System.nanoTime();
    }

    public static void uploadsEnd() {
        double took = (System.nanoTime() - uploadStart) / 1e6;
        frameUploads += took;
        uploads += took;
        longestUpload = Math.max(longestUpload, took);
        passes++;
    }

    public static void frame() {
        long now = System.nanoTime();
        double length = (now - lastFrame) / 1e6;
        lastFrame = now;
        long total = 0;
        for (GarbageCollectorMXBean collector : COLLECTORS) {
            total += Math.max(0, collector.getCollectionTime());
        }
        long collectedNow = total - collected;
        collected = total;
        boolean filling = HorizonFill.filling();
        if (HorizonFill.rush()) {
            lastFilling = now;
            filledBefore = true;
        }
        if (!filledBefore || now - lastFilling > AFTER_NANOS) {
            filledBefore = false;
            reset(now);
            return;
        }
        frames++;
        millis += length;
        worst = Math.max(worst, length);
        collecting += collectedNow;
        if (length > LONG_MILLIS) {
            longFrames++;
            // Whichever took a good part of the frame; the rest is the game, other mods or waiting for a core.
            if (collectedNow > length / 3) {
                longCollecting++;
            } else if (frameUploads > length / 3) {
                longUploading++;
            }
        }
        frameUploads = 0;
        if (now - periodStart >= PERIOD_NANOS) {
            DhTurbo.LOGGER.info(String.format(Locale.ROOT, "[smooth] %s: %d frames, %.1f ms on average, worst %.0f; over %.0f ms: %d"
                            + " (%d collecting garbage, %d uploading, %d neither); garbage %d ms, uploads %.0f ms in %d passes, longest %.1f",
                    !HorizonFill.rush() ? "after" : !filling ? "known ground" : HorizonFill.sharpening() ? "sharpening" : "first view", frames, millis / frames, worst,
                    LONG_MILLIS, longFrames, longCollecting, longUploading, longFrames - longCollecting - longUploading, collecting,
                    uploads, passes, longestUpload));
            reset(now);
        }
    }

    private static void reset(long now) {
        periodStart = now;
        frames = 0;
        millis = 0;
        worst = 0;
        longFrames = 0;
        longCollecting = 0;
        longUploading = 0;
        collecting = 0;
        uploads = 0;
        longestUpload = 0;
        passes = 0;
        frameUploads = 0;
    }
}
