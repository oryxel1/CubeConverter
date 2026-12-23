package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.List;

/** Bedrock pre/post keyframes. A missing endpoint inherits its partner, including shorthand values. */
public record KeyframeCodec<V, M>(JsonDecoder<V> value, JsonDecoder<M> interpolation, M linear) {
    @FunctionalInterface
    public interface Factory<V, M, F> {
        F create(float time, V before, V after, M mode);
    }

    public <F> JsonDecoder<F> frame(float time, Factory<V, M, F> make) {
        return in -> {
            if (!(in.value() instanceof JsonObject)) {
                V sample = value.decode(in);
                return make.create(time, sample, sample, linear);
            }
            if (!in.has("pre") && !in.has("post")) throw new CodecException(in.path(), "Empty keyframe");
            V pre = in.get(in.has("pre") ? "pre" : "post", value);
            V post = in.has("pre") && in.has("post") ? in.get("post", value) : pre;
            return make.create(time, pre, post, in.get("lerp_mode", interpolation, linear));
        };
    }

    public <F> JsonDecoder<List<F>> timeline(JsonDecoder<Float> keys, int limit, float maxTime, Factory<V, M, F> make) {
        return Timeline.frames(keys, time -> frame(time, make), limit, maxTime);
    }
}
