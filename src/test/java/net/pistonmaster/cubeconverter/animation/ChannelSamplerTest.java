package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChannelSamplerTest {
    @Test
    void samplesTheCorrectSideOfAJumpAndUsesSplineNeighbors() {
        var track = BoneTrackReader.read(JsonParser.parseString("""
                {"position":{"0":0,"1":{"pre":4,"post":9},"2":"q.key_frame_lerp_time"},
                 "scale":{"0":0,"1":{"post":8,"lerp_mode":"catmullrom"},"2":0}}
                """).getAsJsonObject(), 4, 3);
        ChannelSampler.Evaluator eval = (v, current, t) -> v instanceof Expression.Constant c ? c.value() : t;
        var origin = new Vector3f();
        assertEquals(2, ChannelSampler.sample(track.position(), .5F, origin, eval).x);
        assertEquals(9, ChannelSampler.sample(track.position(), 1, origin, eval).x);
        assertEquals(4.75F, ChannelSampler.sample(track.position(), 1.5F, origin, eval).x);
        assertEquals(4.5F, ChannelSampler.sample(track.scale(), .5F, origin, eval).x);
    }
}
