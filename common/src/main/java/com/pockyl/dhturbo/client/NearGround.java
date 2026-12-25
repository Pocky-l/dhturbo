package com.pockyl.dhturbo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/**
 * Distant Horizons draws nothing close to the player, where the game's own chunks are. After a teleport or on entering a
 * world they are not there yet: its terrain showed for a moment (DH draws closer while the camera moves fast), then the
 * ground vanished until the chunks came. Until they have, distant terrain is drawn right up to the nearest missing chunk.
 */
public final class NearGround {
    /** Chunks that never come (a server with a shorter view) do not keep this going. */
    private static final long GIVE_UP_NANOS = 30_000_000_000L;
    private static final long CHECK_NANOS = 100_000_000L;
    /** A chunk that has arrived still has to be built before it shows. */
    private static final long BUILD_NANOS = 1_000_000_000L;
    /** What DH's terrain shader adds to the distance. */
    private static final int ADDED_BLOCKS = 16;
    /** From the distance on terrain fades in; it is solid from this many times the distance. */
    private static final float SOLID = 1.5F;
    /** A chunk of overlap so that no gap opens. */
    private static final int OVERLAP_BLOCKS = 16;

    private static final float ALL_LOADED = Float.MAX_VALUE;

    private static volatile long started;
    private static volatile boolean waiting;
    /** Render thread only, from here on. */
    private static long session;
    private static long checked;
    private static float distance;
    private static float next;
    private static long nextSince;

    private NearGround() {
    }

    /** The player has just arrived somewhere. */
    public static void arrived() {
        started = System.nanoTime();
        waiting = true;
    }

    /** How close to the player distant terrain is drawn, in blocks, given what DH wants. */
    public static float distance(float wanted) {
        if (!waiting) {
            return wanted;
        }
        long now = System.nanoTime();
        long start = started;
        if (session != start) {
            session = start;
            if (free() == ALL_LOADED) {
                // Back where everything is still loaded.
                waiting = false;
                return wanted;
            }
            checked = 0;
            distance = 1;
            next = 1;
            nextSince = now;
        }
        if (now - start > GIVE_UP_NANOS) {
            waiting = false;
            return wanted;
        }
        if (checked == 0 || now - checked > CHECK_NANOS) {
            checked = now;
            float free = free();
            if (free != next) {
                // Closer at once, farther only when the new chunks had time to show.
                distance = Math.min(distance, free);
                next = free;
                nextSince = now;
            } else if (now - nextSince > BUILD_NANOS) {
                distance = next;
                if (next == ALL_LOADED) {
                    waiting = false;
                }
            }
        }
        return Math.min(wanted, distance);
    }

    /**
     * How far distant terrain may stay away so that it still covers the nearest missing chunk. What DH wants plays no part:
     * it is much less for the first seconds after a teleport, and the wait would end with chunks still missing farther out.
     */
    private static float free() {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) {
            return 1;
        }
        int centerX = player.getBlockX() >> 4;
        int centerZ = player.getBlockZ() >> 4;
        // The game leaves out the corners of the square: rings beyond this never have all their chunks.
        int radius = minecraft.options.getEffectiveRenderDistance() * 7 / 10 + 1;
        for (int ring = 0; ring <= radius; ring++) {
            for (int x = -ring; x <= ring; x++) {
                // Only the outline: whole rows at both ends, two chunks in between.
                int step = Math.abs(x) == ring ? 1 : Math.max(1, 2 * ring);
                for (int z = -ring; z <= ring; z += step) {
                    if (!level.getChunkSource().hasChunk(centerX + x, centerZ + z)) {
                        return Math.max(1, (ring * 16 - OVERLAP_BLOCKS) / SOLID - ADDED_BLOCKS);
                    }
                }
            }
        }
        return ALL_LOADED;
    }
}
