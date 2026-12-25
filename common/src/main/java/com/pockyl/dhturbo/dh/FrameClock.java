package com.pockyl.dhturbo.dh;

/**
 * The lengths of the frames the player gets, for {@link GameLoad}. Apart from it because the first frames are drawn before
 * the config is loaded. Only additions here: this runs in every frame.
 */
public final class FrameClock {
    /** Frames up to this long are fine on every PC; with a lower frame rate limit, a quarter over that limit. */
    static final double GOOD_MILLIS = 22;
    private static final double LIMITED_MARGIN = 1.25;

    /**
     * Sums over all frames so far. Replaced as a whole, so a worker that reads them never makes the render thread wait.
     *
     * @param squares of the milliseconds
     * @param free    frames nobody watched
     * @param good    length of a frame that is fine with the player's settings
     */
    record Frames(double millis, double squares, long count, long free, double good) {
    }

    private static volatile Frames frames = new Frames(0, 0, 0, 0, GOOD_MILLIS);
    private static long lastFrame;

    private FrameClock() {
    }

    /**
     * A frame ended. Render thread only.
     *
     * @param free     nobody watches: a loading screen or a minimised window
     * @param fpsLimit the player's frame rate limit
     */
    public static void frame(boolean free, int fpsLimit) {
        long now = System.nanoTime();
        double millis = lastFrame == 0 ? 0 : (now - lastFrame) / 1e6;
        lastFrame = now;
        Frames last = frames;
        frames = new Frames(last.millis + millis, last.squares + millis * millis, last.count + 1, last.free + (free ? 1 : 0),
                Math.max(GOOD_MILLIS, 1000.0 / Math.max(1, fpsLimit) * LIMITED_MARGIN));
    }

    static Frames frames() {
        return frames;
    }
}
