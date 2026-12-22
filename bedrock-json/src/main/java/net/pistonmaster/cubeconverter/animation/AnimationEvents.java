package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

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
        return decoder(controller, limit, maxTime).decode(source);
    }

    public static JsonDecoder<AnimationEvents> decoder(boolean controller, int limit, float maxTime) {
        return input -> new AnimationEvents(controller ? List.of() : entries(input.field("timeline"), false, limit, maxTime,
                time -> value -> new Script(time, JsonCodecs.STRING.decode(value))),
                entries(input.field("sound_effects"), controller, limit, maxTime, time -> item ->
                        new Sound(time, item.get("effect", NAME), item.get("locator", NAME))),
                entries(input.field("particle_effects"), controller, limit, maxTime, time -> item ->
                        new Particle(time, item.get("effect", NAME), item.get("locator", NAME),
                                !item.has("bind_to_actor") || item.flag("bind_to_actor"),
                                item.get("pre_effect_script", ExpressionReader.CODEC, new Expression.Constant(0)))));
    }

    private static final JsonDecoder<String> NAME = JsonCodecs.STRING.length(0, 512)
            .validate(name -> name.indexOf(0) < 0, "Invalid event name")
            .when(value -> value instanceof JsonPrimitive primitive && primitive.isString(), in -> "");

    private interface AtTime<T> { JsonDecoder<T> at(float time); }

    private static <T extends Timed> List<T> entries(JsonInput source, boolean controller, int limit,
                                                      float maxTime, AtTime<T> decoder) {
        if (source.value() == null) return List.of();
        if (controller) {
            return decoder.at(0).list(0, limit).decode(source);
        }
        if (source.object().size() > limit) throw source.expected("fewer event times");
        var result = new ArrayList<T>();
        for (String key : source.object().keySet()) {
            float time = source.key(key, BedrockCodecs.TIME);
            var value = source.field(key);
            if (time > maxTime) throw value.expected("valid event time");
            int count = value.value().isJsonArray() ? value.array().size() : 1;
            if (count > limit - result.size()) throw value.expected("fewer events");
            result.addAll(decoder.at(time).singleOrList().decode(value));
        }
        result.sort(Comparator.comparingDouble(Timed::time));
        return List.copyOf(result);
    }

    public float end() {
        float end = 0;
        for (List<? extends Timed> list : List.of(scripts, sounds, particles))
            if (!list.isEmpty()) end = Math.max(end, list.get(list.size() - 1).time());
        return end;
    }
}
