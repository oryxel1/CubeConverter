package net.pistonmaster.cubeconverter.animation;

import java.util.function.DoubleSupplier;

/** One instance of an authored animation. All times are in seconds. */
public final class ClipClock {
    @FunctionalInterface
    public interface Update {
        float time(float previous, float delta);
    }

    /** Dispatch events in (from, to]. A negative start includes events at time zero. */
    @FunctionalInterface
    public interface Events {
        void emit(float from, float to);
    }

    private final float length;
    private final AnimationTiming.Loop loop;
    private final int maxLoopsPerUpdate;
    private float time;
    private float delay = Float.NaN;
    private float previous = -1;
    private boolean completed;

    /** The caller bounds replay work for large seeks and very short loops. */
    public ClipClock(float length, AnimationTiming.Loop loop, int maxLoopsPerUpdate) {
        if (!Float.isFinite(length) || length < 0) throw new IllegalArgumentException("Invalid clip length");
        if (maxLoopsPerUpdate < 1) throw new IllegalArgumentException("Invalid replay budget");
        this.length = length;
        this.loop = loop;
        this.maxLoopsPerUpdate = maxLoopsPerUpdate;
    }

    public float time() { return time; }
    public boolean completed() { return completed; }

    public void reset() {
        time = 0;
        previous = -1;
        delay = Float.NaN;
        completed = false;
    }

    /**
     * Evaluate start_delay once per start and loop_delay once per completed repeat.
     * Return whether the host should sample a pose at time(). Zero length means
     * an unbounded procedural animation.
     */
    public boolean advance(float delta, DoubleSupplier startDelay, Update update, DoubleSupplier loopDelay, Events events) {
        if (!Float.isFinite(delta) || delta < 0) throw new IllegalArgumentException("Invalid animation delta");
        if (Float.isNaN(delay)) delay = delay(startDelay);
        if (delta < delay) {
            delay -= delta;
            return false;
        }
        delta -= delay;
        delay = 0;
        float next = update.time(time, delta);
        if (!Float.isFinite(next)) throw new IllegalArgumentException("Invalid animation time");
        if (next < previous) previous = -1;
        completed = false;
        int loops = 0;
        while (length > 0 && next >= length) {
            completed = true;
            if (previous < length) events.emit(previous, length);
            if (loop != AnimationTiming.Loop.REPEAT) {
                previous = length;
                time = loop == AnimationTiming.Loop.HOLD ? length : next;
                return time <= length;
            }
            if (++loops > maxLoopsPerUpdate) throw new IllegalArgumentException("Animation replay budget exceeded");
            float wait = delay(loopDelay);
            next -= length;
            previous = -1;
            time = 0;
            if (next < wait) {
                delay = wait - next;
                return false;
            }
            next -= wait;
        }
        time = next;
        if (time < 0) return false;
        if (time > previous) events.emit(previous, time);
        previous = time;
        return true;
    }

    private static float delay(DoubleSupplier expression) {
        float value = (float) expression.getAsDouble();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid animation delay");
        return Math.max(0, value);
    }
}
