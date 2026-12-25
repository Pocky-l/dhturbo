package com.pockyl.dhturbo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import org.lwjgl.glfw.GLFW;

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
            boolean free = minecraft.level == null || minecraft.getOverlay() != null
                    || minecraft.screen instanceof LevelLoadingScreen || minecraft.screen instanceof ReceivingLevelScreen
                    || GLFW.glfwGetWindowAttrib(minecraft.getWindow().getWindow(), GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE;
            FrameClock.frame(free, minecraft.getWindow().getFramerateLimit());
            if (DhTurbo.DEBUG) {
                FillReport.frame();
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            DhTurbo.LOGGER.warn("Cannot measure frame times; distant terrain is generated without regard to them", e);
        }
    }
}
