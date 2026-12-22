package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Channel;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Frame;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Rotations;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Step;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Value;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class BoneTrackReader {
    private BoneTrackReader() {}

    public static final JsonCodec<Components> COMPONENTS = JsonCodec.tuple(
            ExpressionReader.CODEC, Components::x, ExpressionReader.CODEC, Components::y,
            ExpressionReader.CODEC, Components::z, Components::new);

    public static JsonDecoder<BoneTrack> decoder(int maxKeys, float maxTime) {
        return JsonDecoder.of(input -> parse(input, maxKeys, maxTime));
    }

    public static BoneTrack read(JsonObject bone, int maxKeys, float maxTime) {
        return decoder(maxKeys, maxTime).decode(bone);
    }

    private static BoneTrack parse(JsonInput bone, int maxKeys, float maxTime) {
        var relative = bone.object().getAsJsonObject("relative_to");
        if (relative != null && (relative.size() != 1 || !relative.has("rotation")
                || !"entity".equals(relative.get("rotation").getAsString())))
            throw new IllegalArgumentException("Invalid relative rotation");
        return new BoneTrack(channel(bone.field("position"), 0, false, maxKeys, maxTime),
                channel(bone.field("rotation"), 0, true, maxKeys, maxTime),
                channel(bone.field("scale"), 1, false, maxKeys, maxTime), relative != null);
    }

    private static Channel channel(JsonInput source, int fallback, boolean rotation, int limit, float maxTime) {
        if (limit < 1 || !(maxTime >= 0)) throw new IllegalArgumentException("Invalid channel limits");
        if (!(source.value() instanceof JsonObject keys)) {
            var constant = value(source, fallback, rotation);
            return new Channel(List.of(new Frame(0, constant, constant, false)));
        }
        if (keys.size() > limit) throw new CodecException(source.path(), "Too many keyframes");
        var frames = new ArrayList<Frame>();
        for (String key : keys.keySet()) {
            var item = source.field(key);
            float time = Float.parseFloat(key);
            if (time > maxTime) throw new CodecException(item.path(), "Keyframe exceeds time limit");
            frames.add(frame(item, time, fallback, rotation));
        }
        frames.sort(Comparator.comparingDouble(Frame::time));
        return new Channel(frames);
    }

    private static Frame frame(JsonInput item, float time, float fallback, boolean rotation) {
        if (!(item.value() instanceof JsonObject key)) {
            var value = value(item, fallback, rotation);
            return new Frame(time, value, value, false);
        }
        if (!key.has("pre") && !key.has("post")) throw new CodecException(item.path(), "Empty keyframe");
        var pre = value(item.field(key.has("pre") ? "pre" : "post"), fallback, rotation);
        var post = key.has("pre") && key.has("post") ? value(item.field("post"), fallback, rotation) : pre;
        String mode = item.get("lerp_mode", JsonCodecs.STRING, "linear");
        if (!mode.equals("linear") && !mode.equals("catmullrom"))
            throw new CodecException(item.field("lerp_mode").path(), "Unknown interpolation");
        return new Frame(time, pre, post, mode.equals("catmullrom"));
    }

    private static final JsonDecoder<Step> STEP = input -> {
        var step = input.object();
        if (step.size() != 1) throw input.expected("one rotation axis");
        var axis = step.keySet().iterator().next();
        if (axis.length() != 1 || !"xyz".contains(axis)) throw input.expected("x, y or z rotation");
        return new Step(axis.charAt(0), input.get(axis, ExpressionReader.CODEC));
    };

    private static Value value(JsonInput source, float fallback, boolean rotation) {
        if (source.value() instanceof JsonArray values) {
            if (rotation && !values.isEmpty() && values.get(0).isJsonObject())
                return new Rotations(STEP.list().decode(source));
            if (values.size() == 3) return COMPONENTS.decode(source);
            if (values.size() != 1) throw source.expected("one or three components");
            source = source.index(0);
        }
        var scalar = source.value() == null ? new Expression.Constant(fallback) : ExpressionReader.CODEC.decode(source);
        return new Components(scalar, scalar, scalar);
    }
}
