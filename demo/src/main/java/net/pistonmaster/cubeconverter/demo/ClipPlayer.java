package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationTiming;
import net.pistonmaster.cubeconverter.animation.Molang;

/** The inspector and controller references use the same timeline and event boundaries. */
final class ClipPlayer {
    private final Viewer viewer;
    private final AnimationClip clip;
    private final Molang.Numbers<RuntimeException> engine;
    private float clock;
    private float delay = -1;
    private boolean initialized;
    boolean finished;

    ClipPlayer(Viewer viewer, AnimationClip clip) {
        this.viewer = viewer;
        this.clip = clip;
        engine = viewer::number;
    }

    void reset() {
        clock = 0;
        delay = -1;
        finished = initialized = false;
    }

    void play(float delta, float weight, Viewer.Pose pose) {
        var timing = clip.timing();
        if (delay < 0) delay = Math.max(0, engine.value(timing.startDelay()));
        if (delay > 0) {
            float waited = Math.min(delay, delta);
            delta -= waited;
            delay -= waited;
            if (delay > 0) return;
        }
        float from = initialized ? clock : -1;
        initialized = true;
        viewer.query("anim_time", clock);
        clock = timing.timeUpdate() == null ? clock + delta : engine.value(timing.timeUpdate());
        if (clock < 0) return;
        float length = clip.length();
        finished = length > 0 && clock >= length;
        viewer.events(clip.events(), clock < from ? -1 : from, length > 0 ? Math.min(clock, length) : clock);
        if (finished && timing.loop() == AnimationTiming.Loop.REPEAT) {
            float delay = Math.max(0, engine.value(timing.loopDelay()));
            // A seek can cross several complete loops. Bound script execution for tiny durations.
            float period = length + delay;
            int loops = (int) ((clock - length) / period);
            for (int i = 0; i < Math.min(loops, 32); i++) viewer.events(clip.events(), -1, length);
            clock = (clock - length) % period - delay;
            if (clock >= 0) viewer.events(clip.events(), -1, clock);
            if (clock < 0) return;
        } else if (finished && timing.loop() == AnimationTiming.Loop.ONCE && clock > length) return;
        float time = length > 0 ? Math.min(length, clock) : clock;
        viewer.query("anim_time", time);
        pose.apply(clip, time, weight * engine.value(timing.weight()));
    }
}
