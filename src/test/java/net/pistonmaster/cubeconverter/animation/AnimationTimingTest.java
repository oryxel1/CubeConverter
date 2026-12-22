package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnimationTimingTest {
    @Test
    void distinguishesHoldFromLoopAndDoesNotExecuteTheClock() {
        var timing = AnimationTimingReader.read(JsonParser.parseString("""
                {"loop":"hold_on_last_frame","anim_time_update":"q.anim_time + v.speed","start_delay":0.5}
                """).getAsJsonObject());
        assertEquals(AnimationTiming.Loop.HOLD, timing.loop());
        assertNull(timing.duration());
        assertEquals(new Expression.Script("q.anim_time + v.speed"), timing.timeUpdate());
        assertEquals(new Expression.Constant(.5F), timing.startDelay());
    }
}
