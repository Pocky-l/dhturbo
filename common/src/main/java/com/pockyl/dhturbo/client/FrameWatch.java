package com.pockyl.dhturbo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

import com.pockyl.dhturbo.DhTurbo;
import com.pockyl.dhturbo.dh.FillReport;
import com.pockyl.dhturbo.dh.FrameClock;

/** Tells the generator how long the player's frames take and whether anybody is watching them. */
public final class FrameWatch {
    private static boolean broken;

    private FrameWatch() {
    }

    /** At the end of every pass of the game loop. */
    public static void frameEnded(Minecraft minecraft) {
        if (broken) {
            return;
        }
        try {
            boolean free = minecraft.level == null || minecraft.gui.overlay() != null
                    || minecraft.gui.screen() instanceof LevelLoadingScreen || minecraft.getWindow().isIconified();
            // Lower while the player is away: the game then slows its frames down by itself.
            FrameClock.frame(free, minecraft.getFramerateLimitTracker().getFramerateLimit());
            if (DhTurbo.DEBUG) {
                FillReport.frame();
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            DhTurbo.LOGGER.warn("Cannot measure frame times; distant terrain is generated without regard to them", e);
        }
    }
}
