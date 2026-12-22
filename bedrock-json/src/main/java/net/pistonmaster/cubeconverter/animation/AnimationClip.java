package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Map;

/** One named animation's body. Length is in seconds, zero for an untimed static pose. */
public record AnimationClip(AnimationTiming timing, Map<String, BoneTrack> bones, AnimationEvents events, float length) {
    public static AnimationClip read(JsonObject source, int maxBones, int maxKeys, int maxEvents, float maxTime) {
        return decoder(new Limits(maxBones, maxKeys, maxEvents, maxTime)).decode(source);
    }

    /** Supplied by the host. Each event category has its own budget. */
    public record Limits(int bones, int keysPerChannel, int events, float seconds) {
        public Limits {
            if (bones < 0 || keysPerChannel < 1 || events < 0 || !(seconds >= 0))
                throw new IllegalArgumentException("Invalid animation limits");
        }
    }

    public static JsonDecoder<AnimationClip> decoder(Limits limits) {
        var tracks = BoneTrackReader.decoder(limits.keysPerChannel, limits.seconds).members(0, limits.bones);
        var timeline = AnimationEvents.decoder(false, limits.events, limits.seconds);
        return JsonDecoder.object(input -> {
            var timing = AnimationTimingReader.DECODER.decode(input);
            var events = timeline.decode(input);
            var bones = input.get("bones", tracks, Map.of());
            float end = events.end();
            for (var bone : bones.values())
                end = Math.max(end, Math.max(bone.position().end(), Math.max(bone.rotation().end(), bone.scale().end())));
            float length = timing.duration() == null ? end : timing.duration();
            if (!(length <= limits.seconds)) throw input.field("animation_length").expected("duration within host limit");
            return new AnimationClip(timing, bones, events, length);
        });
    }
}
