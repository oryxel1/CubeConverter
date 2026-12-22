package net.pistonmaster.cubeconverter.animation;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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

    @Test void exactStartDelaySamplesZeroAndEachLoopGetsItsOwnDelay() {
        var clock = new ClipClock(1, AnimationTiming.Loop.REPEAT, 8);
        var starts = new AtomicInteger();
        var loops = new AtomicInteger();
        var windows = new ArrayList<List<Float>>();
        ClipClock.Events events = (from, to) -> windows.add(List.of(from, to));
        assertTrue(clock.advance(1, starts::incrementAndGet, Float::sum, loops::incrementAndGet, events));
        assertEquals(0, clock.time());
        assertFalse(clock.advance(1.5F, starts::incrementAndGet, Float::sum, loops::incrementAndGet, events));
        assertTrue(clock.completed());
        assertTrue(clock.advance(.75F, starts::incrementAndGet, Float::sum, loops::incrementAndGet, events));
        assertEquals(.25F, clock.time());
        assertEquals(1, starts.get());
        assertEquals(1, loops.get());
        assertEquals(List.of(List.of(-1F, 0F), List.of(0F, 1F), List.of(-1F, .25F)), windows);
        assertTrue(clock.advance(3, starts::incrementAndGet, Float::sum, loops::incrementAndGet, events));
        assertEquals(.25F, clock.time());
        assertEquals(2, loops.get());
    }

    @Test void aLargeStepEvaluatesEachLoopDelayAndIncludesBothSidesOfEveryWrap() {
        var clock = new ClipClock(1, AnimationTiming.Loop.REPEAT, 8);
        var loops = new AtomicInteger();
        var windows = new ArrayList<List<Float>>();
        assertTrue(clock.advance(5.5F, () -> 0, Float::sum, loops::incrementAndGet,
                (from, to) -> windows.add(List.of(from, to))));
        assertEquals(2, loops.get());
        assertEquals(List.of(List.of(-1F, 1F), List.of(-1F, 1F), List.of(-1F, .5F)), windows);
    }

    @Test void heldAndOneShotClipsNeverEvaluateLoopDelayOrRepeatTheEndEvent() {
        for (var mode : List.of(AnimationTiming.Loop.ONCE, AnimationTiming.Loop.HOLD)) {
            var clock = new ClipClock(1, mode, 8);
            assertTrue(clock.advance(1, () -> 0, Float::sum, () -> fail(), (from, to) -> assertEquals(1, to)));
            assertEquals(mode == AnimationTiming.Loop.HOLD,
                    clock.advance(.5F, () -> fail(), Float::sum, () -> fail(), (from, to) -> fail()));
        }
    }
}
