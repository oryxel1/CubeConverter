package net.pistonmaster.cubeconverter.animation;

import java.util.function.DoubleSupplier;

/** One animation instance. A render tick samples one event window, while a seek can cross several loops. */
public final class ClipClock {
    @FunctionalInterface
    public interface Update {
        float time(float previous, float delta);
    }

    public record Window(float from, float to, float delta) {
        public boolean contains(float time) { return from < time && time <= to; }
    }

    @FunctionalInterface
    public interface Events {
        void emit(float from, float to);
    }

    private final float length;
    private final AnimationTiming.Loop loop;
    private float time;
    private float delay = Float.NaN;
    private float previous = -1;
    private boolean completed;

    public ClipClock(float length, AnimationTiming.Loop loop) {
        if (!Float.isFinite(length) || length < 0) throw new IllegalArgumentException("Invalid clip length");
        this.length = length;
        this.loop = loop;
    }

    public float time() { return time; }
    public boolean completed() { return completed; }
    public boolean stopped() { return length > 0 && loop == AnimationTiming.Loop.ONCE && time > length; }

    public void reset() {
        time = 0;
        previous = -1;
        delay = Float.NaN;
        completed = false;
    }

    /** Native playback retains the full delta when a delay reaches exactly zero. */
    public Window tick(float delta, DoubleSupplier startDelay, Update update, DoubleSupplier loopDelay) {
        if (Float.isNaN(delay)) delay = Math.max(0, (float) startDelay.getAsDouble());
        if (delay > 0) {
            delay -= delta;
            if (delay > 0) return null;
            if (delay < 0) delta = -delay;
        }
        time = update.time(time, delta);
        if (length > 0 && time >= length) {
            completed = true;
            delay = 0;
        }
        if (length > 0 && loop == AnimationTiming.Loop.HOLD) time = Math.min(time, length);
        if (loop == AnimationTiming.Loop.REPEAT && completed) {
            // The completion flag stays set after the first wrap.
            delay = Math.max(0, (float) loopDelay.getAsDouble());
            if (time > length) {
                previous = -1;
                time %= length;
            }
        }
        if (stopped()) return null;
        Window window = new Window(previous, time, delta);
        previous = time;
        return window;
    }

    /** Scrub through events, including the end and start of a loop. Bound work for tiny periods. */
    public boolean seek(float delta, DoubleSupplier startDelay, Update update, DoubleSupplier loopDelay, Events events) {
        if (Float.isNaN(delay)) delay = Math.max(0, (float) startDelay.getAsDouble());
        if (delay > 0) {
            float waited = Math.min(delay, delta);
            delta -= waited;
            delay -= waited;
            if (delay > 0) return false;
        }
        time = update.time(time, delta);
        if (time < 0) return false;
        completed = length > 0 && time >= length;
        events.emit(time < previous ? -1 : previous, length > 0 ? Math.min(time, length) : time);
        if (completed && loop == AnimationTiming.Loop.REPEAT) {
            float wait = Math.max(0, (float) loopDelay.getAsDouble());
            float period = length + wait;
            int loops = (int) ((time - length) / period);
            for (int i = 0; i < Math.min(loops, 32); i++) events.emit(-1, length);
            time = (time - length) % period - wait;
            if (time >= 0) events.emit(-1, time);
        }
        previous = time;
        return time >= 0 && !stopped();
    }
}
