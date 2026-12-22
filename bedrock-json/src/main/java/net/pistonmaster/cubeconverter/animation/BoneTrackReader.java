package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Channel;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Frame;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Rotations;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Step;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Value;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class BoneTrackReader {
    private BoneTrackReader() {}

    public static BoneTrack read(JsonObject bone, int maxKeys, float maxTime) {
        var relative = bone.getAsJsonObject("relative_to");
        if (relative != null && (relative.size() != 1 || !relative.has("rotation")
                || !"entity".equals(relative.get("rotation").getAsString())))
            throw new IllegalArgumentException("Invalid relative rotation");
        return new BoneTrack(channel(bone.get("position"), 0, false, maxKeys, maxTime),
                channel(bone.get("rotation"), 0, true, maxKeys, maxTime),
                channel(bone.get("scale"), 1, false, maxKeys, maxTime), relative != null);
    }

    private static Channel channel(JsonElement source, int fallback, boolean rotation, int limit, float maxTime) {
        if (limit < 1 || !(maxTime >= 0)) throw new IllegalArgumentException("Invalid channel limits");
        if (!(source instanceof JsonObject keys)) {
            var constant = value(source, fallback, rotation);
            return new Channel(List.of(new Frame(0, constant, constant, false)));
        }
        if (keys.size() > limit) throw new IllegalArgumentException("Too many keyframes");
        var frames = new ArrayList<Frame>();
        for (var entry : keys.entrySet()) {
            float time = Float.parseFloat(entry.getKey());
            if (time > maxTime) throw new IllegalArgumentException("Keyframe exceeds time limit");
            var item = entry.getValue();
            if (item instanceof JsonObject key) {
                if (!key.has("pre") && !key.has("post")) throw new IllegalArgumentException("Empty keyframe");
                var pre = value(key.has("pre") ? key.get("pre") : key.get("post"), fallback, rotation);
                var post = key.has("pre") && key.has("post") ? value(key.get("post"), fallback, rotation) : pre;
                String mode = key.has("lerp_mode") ? key.get("lerp_mode").getAsString() : "linear";
                if (!mode.equals("linear") && !mode.equals("catmullrom"))
                    throw new IllegalArgumentException("Unknown interpolation");
                frames.add(new Frame(time, pre, post, mode.equals("catmullrom")));
            } else {
                var value = value(item, fallback, rotation);
                frames.add(new Frame(time, value, value, false));
            }
        }
        frames.sort(Comparator.comparingDouble(Frame::time));
        return new Channel(frames);
    }

    private static Value value(JsonElement source, float fallback, boolean rotation) {
        if (source instanceof JsonArray values) {
            if (rotation && !values.isEmpty() && values.get(0).isJsonObject()) {
                var steps = new ArrayList<Step>();
                for (var item : values) {
                    if (!(item instanceof JsonObject step) || step.size() != 1)
                        throw new IllegalArgumentException("Invalid rotation step");
                    var axis = step.entrySet().iterator().next();
                    if (axis.getKey().length() != 1 || !"xyz".contains(axis.getKey()))
                        throw new IllegalArgumentException("Invalid rotation axis");
                    steps.add(new Step(axis.getKey().charAt(0), ExpressionReader.read(axis.getValue(), 0)));
                }
                return new Rotations(steps);
            }
            if (values.size() == 3) return new Components(ExpressionReader.read(values.get(0), fallback),
                    ExpressionReader.read(values.get(1), fallback), ExpressionReader.read(values.get(2), fallback));
            if (values.size() != 1) throw new IllegalArgumentException("Expected one or three components");
            source = values.get(0);
        }
        var scalar = ExpressionReader.read(source, fallback);
        return new Components(scalar, scalar, scalar);
    }
}
