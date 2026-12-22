package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.AnimationTiming.Loop;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

public final class AnimationTimingReader {
    private AnimationTimingReader() {}

    public static final JsonDecoder<AnimationTiming> DECODER = JsonDecoder.object(source -> {
        Float duration = source.get("animation_length", JsonCodecs.NUMBER, null);
        if (duration != null && duration < 0)
            throw new IllegalArgumentException("Invalid animation length");
        String loop = source.get("loop", JsonCodecs.TEXT, "false");
        return new AnimationTiming(duration, switch (loop) {
            case "true" -> Loop.REPEAT;
            case "false" -> Loop.ONCE;
            case "hold_on_last_frame" -> Loop.HOLD;
            default -> throw new IllegalArgumentException("Invalid animation loop mode");
        }, source.flag("override_previous_animation"),
                source.get("blend_weight", ExpressionReader.CODEC, new Expression.Constant(1)),
                source.get("anim_time_update", ExpressionReader.CODEC, null),
                source.get("start_delay", ExpressionReader.CODEC, new Expression.Constant(0)),
                source.get("loop_delay", ExpressionReader.CODEC, new Expression.Constant(0)));
    });

    public static AnimationTiming read(JsonObject source) { return DECODER.decode(source); }
}
