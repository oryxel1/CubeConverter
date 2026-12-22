package net.pistonmaster.cubeconverter.animation;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrackSamplingTest {
    @Test
    void samplesThePostValueAtADiscontinuousKeyWithoutAParser() {
        var zero = new Expression.Constant(0);
        var before = new BoneTrack.Components(zero, zero, zero);
        var after = new BoneTrack.Components(new Expression.Constant(5), zero, zero);
        var channel = new BoneTrack.Channel(List.of(new BoneTrack.Frame(1, before, after, false)));
        ChannelSampler.Evaluator numbers = (expression, current, t) -> ((Expression.Constant) expression).value();
        assertEquals(0, ChannelSampler.sample(channel, .99f, new Vector3f(), numbers).x());
        assertEquals(5, ChannelSampler.sample(channel, 1, new Vector3f(), numbers).x());
    }
}
