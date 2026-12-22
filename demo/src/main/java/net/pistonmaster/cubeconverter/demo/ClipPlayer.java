package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.ClipClock;
import net.pistonmaster.cubeconverter.animation.Molang;

/** The inspector and controller references use the same timeline and event boundaries. */
final class ClipPlayer {
    private final Viewer viewer;
    private final AnimationClip clip;
    private final Molang.Numbers<RuntimeException> engine;
    private final ClipClock clock;
    boolean finished;

    ClipPlayer(Viewer viewer, AnimationClip clip) {
        this.viewer = viewer;
        this.clip = clip;
        clock = new ClipClock(clip.length(), clip.timing().loop(), 32);
        engine = viewer::number;
    }

    void reset() {
        clock.reset();
        finished = false;
    }

    void play(float delta, float weight, Viewer.Pose pose) {
        var timing = clip.timing();
        viewer.query("delta_time", delta);
        boolean active = clock.advance(delta, () -> engine.value(timing.startDelay()), (previous, elapsed) -> {
            viewer.query("anim_time", previous);
            viewer.query("delta_time", elapsed);
            return timing.timeUpdate() == null ? previous + elapsed : engine.value(timing.timeUpdate());
        }, () -> {
            viewer.query("anim_time", clip.length());
            return engine.value(timing.loopDelay());
        }, (from, to) -> viewer.events(clip.events(), from, to));
        viewer.query("delta_time", delta);
        finished = clock.completed();
        if (!active) return;
        float time = clock.time();
        viewer.query("anim_time", time);
        pose.apply(clip, time, weight * engine.value(timing.weight()));
    }
}
