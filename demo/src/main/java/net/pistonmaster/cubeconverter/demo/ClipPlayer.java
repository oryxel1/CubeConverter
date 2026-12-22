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
        clock = new ClipClock(clip.length(), clip.timing().loop());
        engine = viewer::number;
    }

    void reset() {
        clock.reset();
        finished = false;
    }

    void play(float delta, float weight, Viewer.Pose pose) {
        var timing = clip.timing();
        boolean active = clock.seek(delta, () -> engine.value(timing.startDelay()), (previous, elapsed) -> {
            viewer.query("anim_time", previous);
            return timing.timeUpdate() == null ? previous + elapsed : engine.value(timing.timeUpdate());
        }, () -> engine.value(timing.loopDelay()), (from, to) -> viewer.events(clip.events(), from, to));
        finished = clock.completed();
        if (!active) return;
        float time = clip.length() > 0 ? Math.min(clip.length(), clock.time()) : clock.time();
        viewer.query("anim_time", time);
        pose.apply(clip, time, weight * engine.value(timing.weight()));
    }
}
