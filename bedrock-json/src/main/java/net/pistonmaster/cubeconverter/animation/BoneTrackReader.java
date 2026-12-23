package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Channel;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Frame;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Rotations;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Step;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Value;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.KeyframeCodec;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.List;

public final class BoneTrackReader {
    private BoneTrackReader() {}

    public static final JsonCodec<Components> COMPONENTS = ExpressionReader.COMPONENTS;

    public static JsonDecoder<BoneTrack> decoder(int maxKeys, float maxTime) {
        return JsonDecoder.of(input -> parse(input, maxKeys, maxTime));
    }

    public static BoneTrack read(JsonObject bone, int maxKeys, float maxTime) {
        return decoder(maxKeys, maxTime).decode(bone);
    }

    private static BoneTrack parse(JsonInput bone, int maxKeys, float maxTime) {
        var relative = bone.get("relative_to", JsonCodecs.TEXT.singletonEntry(
                (key, value) -> key.equals("rotation") && value.equals("entity"))
                .validate(Boolean::booleanValue, "Invalid relative rotation"), false);
        return new BoneTrack(channel(bone.field("position"), 0, false, maxKeys, maxTime),
                channel(bone.field("rotation"), 0, true, maxKeys, maxTime),
                channel(bone.field("scale"), 1, false, maxKeys, maxTime), relative);
    }

    private static Channel channel(JsonInput source, int fallback, boolean rotation, int limit, float maxTime) {
        if (limit < 1 || !(maxTime >= 0)) throw new IllegalArgumentException("Invalid channel limits");
        var frames = new KeyframeCodec<Value, String>(input -> value(input, fallback, rotation),
                BedrockCodecs.INTERPOLATION, "linear");
        KeyframeCodec.Factory<Value, String, Frame> make = (time, pre, post, mode) ->
                new Frame(time, pre, post, mode.equals("catmullrom"));
        if (!(source.value() instanceof JsonObject)) return new Channel(List.of(frames.frame(0, make).decode(source)));
        return new Channel(frames.timeline(BedrockCodecs.TIME, limit, maxTime, make).decode(source));
    }

    private static final JsonDecoder<Step> STEP = ExpressionReader.CODEC.singletonEntry(
            BedrockCodecs.ROTATION_AXIS, (axis, expression) -> new Step(axis.charAt(0), expression));

    private static Value value(JsonInput source, float fallback, boolean rotation) {
        if (rotation && source.value() instanceof JsonArray values && !values.isEmpty() && values.get(0).isJsonObject())
            return new Rotations(STEP.list().decode(source));
        if (source.value() != null) return ExpressionReader.MOLANG_VEC3.decode(source);
        var scalar = new Expression.Constant(fallback);
        return new Components(scalar, scalar, scalar);
    }
}
