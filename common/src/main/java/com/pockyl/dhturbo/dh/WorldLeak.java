package com.pockyl.dhturbo.dh;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import com.pockyl.dhturbo.DhTurbo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Developer tool: says in the log when a world the player left is still in memory a while after the next one loaded. Only with
 * {@link DhTurbo#DEBUG}: it collects garbage, which stops the game for a moment.
 */
final class WorldLeak {
    /** Distant Horizons lets go of an old level within half a minute. */
    private static final int WAIT_SECONDS = 60;
    private static final List<WeakReference<ServerLevel>> LEVELS = new ArrayList<>();

    private WorldLeak() {
    }

    /** A level got its generator. */
    static synchronized void loaded(ServerLevel level) {
        boolean left = false;
        for (WeakReference<ServerLevel> each : LEVELS) {
            ServerLevel old = each.get();
            left |= old != null && old.getServer() != level.getServer();
        }
        LEVELS.add(new WeakReference<>(level));
        if (left) {
            CompletableFuture.delayedExecutor(WAIT_SECONDS, TimeUnit.SECONDS).execute(() -> report(level.getServer()));
        }
    }

    private static synchronized void report(MinecraftServer current) {
        System.gc();
        LEVELS.removeIf(each -> each.get() == null);
        List<String> kept = new ArrayList<>();
        for (WeakReference<ServerLevel> each : LEVELS) {
            ServerLevel old = each.get();
            if (old != null && old.getServer() != current) {
                kept.add(old.dimension().identifier().toString());
            }
        }
        Runtime runtime = Runtime.getRuntime();
        DhTurbo.LOGGER.info("[leak] levels of worlds left before that are still in memory: {}; {} MB in use", kept,
                runtime.totalMemory() - runtime.freeMemory() >> 20);
    }
}
