package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record AnimationEvents(List<Script> scripts, List<Sound> sounds, List<Particle> particles) {
    public interface Timed { float time(); }
    public record Script(float time, String source) implements Timed {}
    public record Sound(float time, String effect, String locator) implements Timed {}
    public record Particle(float time, String effect, String locator, boolean attached, Expression initialization)
            implements Timed {}

    public static AnimationEvents read(JsonObject source, boolean controller, int limit, float maxTime) {
        return new AnimationEvents(controller ? List.of() : entries(source.get("timeline"), false, limit, maxTime,
                (time, value) -> {
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
                        throw new IllegalArgumentException("Expected a timeline script");
                    return new Script(time, value.getAsString());
                }), entries(source.get("sound_effects"), controller, limit, maxTime, (time, value) -> {
                    var item = value.getAsJsonObject();
                    return new Sound(time, name(item.get("effect")), name(item.get("locator")));
                }), entries(source.get("particle_effects"), controller, limit, maxTime, (time, value) -> {
                    var item = value.getAsJsonObject();
                    return new Particle(time, name(item.get("effect")), name(item.get("locator")),
                            !item.has("bind_to_actor") || item.get("bind_to_actor").getAsBoolean(),
                            ExpressionReader.read(item.get("pre_effect_script"), 0));
                }));
    }

    private static String name(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return "";
        String name = value.getAsString();
        if (name.length() > 512 || name.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid event name");
        return name;
    }

    private interface Decoder<T> { T decode(float time, JsonElement value); }

    private static <T extends Timed> List<T> entries(JsonElement source, boolean controller, int limit,
                                                      float maxTime, Decoder<T> decoder) {
        if (source == null) return List.of();
        var result = new ArrayList<T>();
        if (controller) {
            var values = source.getAsJsonArray();
            if (values.size() > limit) throw new IllegalArgumentException("Too many controller effects");
            for (var item : values) result.add(decoder.decode(0, item));
        } else {
            var times = source.getAsJsonObject();
            if (times.size() > limit) throw new IllegalArgumentException("Too many event times");
            for (var entry : times.entrySet()) {
                float time = Float.parseFloat(entry.getKey());
                if (!Float.isFinite(time) || time < 0 || time > maxTime)
                    throw new IllegalArgumentException("Invalid event time");
                var value = entry.getValue();
                int count = value.isJsonArray() ? value.getAsJsonArray().size() : 1;
                if (count > limit - result.size()) throw new IllegalArgumentException("Too many events");
                if (value.isJsonArray()) {
                    for (var item : value.getAsJsonArray()) result.add(decoder.decode(time, item));
                } else result.add(decoder.decode(time, value));
            }
            result.sort(Comparator.comparingDouble(Timed::time));
        }
        return List.copyOf(result);
    }

    public float end() {
        float end = 0;
        for (List<? extends Timed> list : List.of(scripts, sounds, particles))
            if (!list.isEmpty()) end = Math.max(end, list.get(list.size() - 1).time());
        return end;
    }
}
