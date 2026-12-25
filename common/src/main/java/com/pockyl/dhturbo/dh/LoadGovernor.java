package com.pockyl.dhturbo.dh;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides how many workers may run at once, from what the player gets meanwhile: the length of frames and of server ticks.
 * How much a PC can spare differs too much for a fixed share of its cores, so this tries: when frames get long the workers
 * first step back behind the game's own threads, which costs nothing where cores are idle, then fewer of them run, and what
 * the measurement says then is the PC without this load, the baseline. After that the generator may cost a quarter of the
 * frame rate and no more. When fewer workers changed nothing, the PC is slow for another reason (its graphics card, another
 * mod): all workers come back, or distant terrain would crawl for no gain.
 * <p>
 * Pure arithmetic: one call per measured period, all of it measured under the current {@link #limit}.
 */
public final class LoadGovernor {
    /** A signal may get this much worse than without the generator. */
    private static final double SLOWDOWN = 1.25;
    /** Fewer workers were worth it when the signal fell at least to this share. */
    private static final double RELIEF = 0.85;
    /** Periods in a row that must be bad: a single hitch (loading a class, collecting garbage) says nothing. */
    private static final int BAD_PERIODS = 2;
    /** The first periods at the floor do not count, Distant Horizons still works on the tiles before; then this many do. */
    private static final int FLOOR_SETTLES = 1;
    private static final int FLOOR_PERIODS = 4;
    /** Periods between two steps up, and the longest wait after steps up that turned out to be one too many. */
    private static final int STEP_PERIODS = 2;
    private static final int LONGEST_HOLD = 32;
    /** Quiet periods with all workers after which the last trouble is over. */
    private static final int SETTLED_PERIODS = 20;
    /** Periods all workers run in peace after fewer were of no use; doubles each time. */
    private static final int FIRST_TRUST = 20;
    private static final int LONGEST_TRUST = 320;
    /** How fast the baseline follows better values: a glance at the sky is no reason to expect that everywhere. */
    private static final double BASE_FOLLOW = 0.1;
    /** Weight of the newest period in the smoothed value: one period says little when frames are uneven. */
    private static final double SMOOTHING = 0.4;

    /** Something that gets worse under load, in milliseconds. */
    public static final class Signal {
        /** Up to here nobody notices, whatever the baseline is. */
        private double good;
        private double value = Double.NaN;
        /** The values since the limit last changed, newest first in weight. */
        private double smooth = Double.NaN;
        /** Sum and number of the values at the floor. */
        private double floorSum;
        private int floorCount;
        /** The value without the generator's load, NaN until known. */
        private double base = Double.NaN;
        /** The value that made the workers fewer, NaN when this signal was not the reason. */
        private double before = Double.NaN;

        private Signal(double good) {
            this.good = good;
        }

        /** The value of the period just measured; NaN when there is none. */
        public void measured(double millis) {
            value = millis;
            if (!Double.isNaN(millis)) {
                smooth = Double.isNaN(smooth) ? millis : smooth + (millis - smooth) * SMOOTHING;
            }
        }

        public void good(double millis) {
            good = millis;
        }

        private double target() {
            return Double.isNaN(base) ? good : Math.max(good, base * SLOWDOWN);
        }

        private boolean bad() {
            return value > target() && smooth > target();
        }
    }

    private final int max;
    private final int floor;
    private final List<Signal> signals = new ArrayList<>();
    /** The step above {@link #max}: all workers, on a par with the game's threads. */
    private final int top;
    /** Workers that may run, or {@link #top}. */
    private volatile int step;
    private int badPeriods;
    private int floorPeriods;
    private int quietPeriods;
    /** Quiet periods needed before the next step up. */
    private int hold = STEP_PERIODS;
    /** The last change was a step up: when it is too much, the step before was right. */
    private boolean steppedUp;
    /** Workers something else allows meanwhile: cutting down starts from there. */
    private int cap;
    private int trust;
    private int nextTrust = FIRST_TRUST;

    /** @param max workers when nothing suffers; a quarter of them always runs, so the view fills on every PC */
    public LoadGovernor(int max) {
        this.max = Math.max(1, max);
        this.floor = Math.max(1, max / 4);
        this.top = this.max + 1;
        this.step = top;
        this.cap = this.max;
    }

    /** Only this many workers run for now, whatever {@link #limit} says. */
    public void cap(int workers) {
        cap = Math.max(1, Math.min(max, workers));
    }

    /** A new load begins: that fewer workers were of no use before says nothing about it. */
    public void forgetTrust() {
        trust = 0;
        nextTrust = FIRST_TRUST;
    }

    /** @param good the value in milliseconds up to which this signal is fine on every PC */
    public Signal signal(double good) {
        Signal signal = new Signal(good);
        signals.add(signal);
        return signal;
    }

    /** Workers that may run now. */
    public int limit() {
        return Math.min(step, max);
    }

    /** Whether the game has nothing to complain about: the workers may compete with its threads. */
    public boolean unrestrained() {
        return step == top;
    }

    public int max() {
        return max;
    }

    /** Nobody is looking (a loading screen, a minimised window): all workers, and nothing measured before counts. */
    public void release() {
        step = top;
        badPeriods = 0;
        quietPeriods = 0;
        changed();
        hold = STEP_PERIODS;
        steppedUp = false;
        trust = 0;
        signals.forEach(signal -> signal.before = Double.NaN);
    }

    /** The last period went by without any work of the generator: its values are the baseline. */
    public void idle() {
        for (Signal signal : signals) {
            if (!Double.isNaN(signal.value)) {
                signal.base = Double.isNaN(signal.base) ? signal.value
                        : signal.base + (signal.value - signal.base) * SMOOTHING;
            }
        }
    }

    /** Judges the period just measured and sets the limit for the next one. */
    public void update() {
        for (Signal signal : signals) {
            if (signal.value < signal.base) {
                signal.base += (signal.value - signal.base) * BASE_FOLLOW;
            }
        }
        if (trust > 0) {
            trust--;
            return;
        }
        if (step == floor) {
            atFloor();
        } else if (signals.stream().anyMatch(Signal::bad)) {
            quietPeriods = 0;
            if (++badPeriods >= BAD_PERIODS) {
                fewer();
            }
        } else {
            badPeriods = 0;
            quietPeriods++;
            if (step < top && quietPeriods >= hold) {
                more();
            } else if (step == top && quietPeriods == SETTLED_PERIODS) {
                hold = STEP_PERIODS;
                steppedUp = false;
                signals.forEach(signal -> signal.before = Double.NaN);
            }
        }
    }

    private void fewer() {
        badPeriods = 0;
        for (Signal signal : signals) {
            if (Double.isNaN(signal.before) && signal.bad()) {
                signal.before = signal.smooth;
            }
        }
        if (steppedUp) {
            hold = Math.min(LONGEST_HOLD, hold * 2);
        }
        step = steppedUp || step == top ? step - 1 : Math.max(floor, Math.min(step, cap) / 2);
        steppedUp = false;
        changed();
    }

    /** The limit changed: values from before say nothing about it. */
    private void changed() {
        floorPeriods = 0;
        for (Signal signal : signals) {
            signal.smooth = Double.NaN;
            signal.floorSum = 0;
            signal.floorCount = 0;
        }
    }

    private void more() {
        quietPeriods = 0;
        step++;
        steppedUp = true;
        changed();
    }

    private void atFloor() {
        if (++floorPeriods <= FLOOR_SETTLES) {
            return;
        }
        for (Signal signal : signals) {
            if (!Double.isNaN(signal.value)) {
                signal.floorSum += signal.value;
                signal.floorCount++;
            }
        }
        if (floorPeriods < FLOOR_SETTLES + FLOOR_PERIODS) {
            return;
        }
        boolean relief = false;
        boolean reason = false;
        for (Signal signal : signals) {
            if (signal.floorCount == 0) {
                continue;
            }
            signal.base = signal.floorSum / signal.floorCount;
            if (!Double.isNaN(signal.before)) {
                reason = true;
                relief |= signal.base <= signal.before * RELIEF;
            }
        }
        if (reason && !relief) {
            release();
            trust = nextTrust;
            nextTrust = Math.min(LONGEST_TRUST, nextTrust * 2);
        } else if (floorPeriods >= FLOOR_SETTLES + FLOOR_PERIODS + hold - STEP_PERIODS) {
            more();
        }
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (Signal signal : signals) {
            text.append(String.format(Locale.ROOT, "%s%.1f ms (fine up to %.1f, alone %.1f)", text.isEmpty() ? "" : ", ",
                    signal.value, signal.target(), signal.base));
        }
        return text.toString();
    }
}
