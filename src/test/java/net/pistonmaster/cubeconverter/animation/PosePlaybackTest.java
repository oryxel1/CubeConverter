package net.pistonmaster.cubeconverter.animation;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PosePlaybackTest {
    @Test void stateBlendTakesTheShortArcAndPreservesTheUnderlyingPose() {
        var before = new BonePose().set(new Vector3f(), new Vector3f(170, 0, 0), new Vector3f(1), true);
        var after = new BonePose().set(new Vector3f(4), new Vector3f(-170, 0, 0), new Vector3f(3), false);
        var base = new BonePose().compose(new Vector3f(2), new Vector3f(), new Vector3f(2), false, .5F);
        var result = new BonePose().set(base).blend(before, after, new Vector3f(), .5F);
        assertEquals(180, result.rotation().x());
        assertTrue(result.entityRelative());
        assertEquals(3, result.scale().x());
        assertEquals(2, result.weight(base, .5F).position().x());
        assertEquals(170, before.rotation().x());
    }

    @Test void delayConsumesOnlyTheWaitingPartOfTheFirstActiveTick() {
        var clock = new ClipClock(1, AnimationTiming.Loop.ONCE);
        assertNull(clock.tick(.25F, () -> .5, Float::sum, () -> 0));
        var active = clock.tick(.5F, () -> .5, Float::sum, () -> 0);
        assertEquals(.25F, active.delta());
        assertEquals(.25F, active.to());
    }

    @Test void ticksDispatchOnceAtTheBoundaryAndRestartTheWindowAfterWrapping() {
        var clock = new ClipClock(1, AnimationTiming.Loop.REPEAT);
        var first = clock.tick(1, () -> 1, Float::sum, () -> 0);
        assertTrue(first.contains(1));
        assertTrue(clock.completed());
        assertFalse(clock.tick(0, () -> 0, Float::sum, () -> 0).contains(1));
        var wrapped = clock.tick(.25F, () -> 0, Float::sum, () -> 0);
        assertTrue(wrapped.contains(0));
        assertEquals(.25F, clock.time());
        clock.reset();
        assertFalse(clock.completed());
    }
}
