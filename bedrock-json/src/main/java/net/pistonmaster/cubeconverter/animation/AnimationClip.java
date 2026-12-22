package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** One named animation's body. Length is in seconds, zero for an untimed static pose. */
public record AnimationClip(AnimationTiming timing, Map<String, BoneTrack> bones, AnimationEvents events, float length) {
    public static AnimationClip read(JsonObject source, int maxBones, int maxKeys, int maxEvents, float maxTime) {
        var timing = AnimationTimingReader.read(source);
        var events = AnimationEvents.read(source, false, maxEvents, maxTime);
        float end = events.end();
        var bones = new LinkedHashMap<String, BoneTrack>();
        if (source.has("bones")) {
            var definitions = source.getAsJsonObject("bones");
            if (definitions.size() > maxBones) throw new IllegalArgumentException("Too many bones");
            for (var entry : definitions.entrySet()) {
                var bone = BoneTrackReader.read(entry.getValue().getAsJsonObject(), maxKeys, maxTime);
                bones.put(entry.getKey(), bone);
                end = Math.max(end, Math.max(bone.position().end(), Math.max(bone.rotation().end(), bone.scale().end())));
            }
        }
        float length = timing.duration() == null ? end : timing.duration();
        if (!(length <= maxTime)) throw new IllegalArgumentException("Animation exceeds duration limit");
        return new AnimationClip(timing, Collections.unmodifiableMap(bones), events, length);
    }
}
