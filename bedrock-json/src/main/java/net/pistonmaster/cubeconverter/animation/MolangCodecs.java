package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;

import java.util.List;
import java.util.function.BiFunction;

/** Authored expression text is kept separate from evaluation and host-specific compilation. */
public final class MolangCodecs {
    private MolangCodecs() {}

    public static final JsonCodec<String> EXPRESSION = JsonCodec.of(JsonCodecs.STRING::encode, JsonCodecs.TEXT);
    public static final JsonDecoder<String> CONDITION = JsonDecoder.of(in -> {
        if (in.value() == null || in.value().isJsonNull()) return "1";
        var value = in.value().getAsJsonPrimitive();
        return value.isBoolean() ? (value.getAsBoolean() ? "1" : "0") : value.getAsString();
    });

    private static boolean string(JsonElement value) {
        return value instanceof JsonPrimitive primitive && primitive.isString();
    }

    public static final JsonDecoder<List<String>> SCRIPT = JsonCodecs.STRING.map(List::of)
            .when(MolangCodecs::string, JsonCodecs.STRING.listWhere(MolangCodecs::string)
                    .when(JsonArray.class::isInstance, in -> List.of()));

    public static final JsonDecoder<List<String>> SEQUENCE = EXPRESSION.listWhere(value -> !value.isJsonObject());
    public static final JsonDecoder<List<String>> INITIALIZE = SEQUENCE.when(JsonArray.class::isInstance, SCRIPT);

    public static <T> JsonDecoder<List<T>> assignments(BiFunction<String, String, T> make, boolean primitivesOnly) {
        return JsonDecoder.flatten(EXPRESSION.entries(value -> !primitivesOnly || value.isJsonPrimitive(), make)
                .when(JsonElement::isJsonObject, in -> List.of()));
    }

    public static <T> JsonDecoder<List<T>> bindings(BiFunction<String, String, T> create, boolean primitivesOnly) {
        var entries = EXPRESSION.entries(value -> !primitivesOnly || value.isJsonPrimitive(), create);
        return JsonDecoder.flatten(entries.when(JsonElement::isJsonObject,
                in -> List.of(create.apply(EXPRESSION.decode(in), ""))));
    }

    /** Visibility references allow exactly one conditional name per object. */
    public static <T> JsonDecoder<T> reference(BiFunction<String, String, T> create) {
        return JsonCodecs.STRING.map(name -> create.apply(name, "1"))
                .when(MolangCodecs::string, CONDITION.singletonEntry(create));
    }

    public record Pair(String u, String v) {}

    public static JsonDecoder<Pair> vec2(String fallback) {
        return in -> {
            if (!(in.value() instanceof JsonArray pair) || pair.size() != 2) return new Pair(fallback, fallback);
            return new Pair(component(pair.get(0), fallback), component(pair.get(1), fallback));
        };
    }

    private static String component(JsonElement value, String fallback) {
        return value instanceof JsonPrimitive p && !p.isBoolean() ? p.getAsString() : fallback;
    }

    private static final JsonCodec<String> CHANNEL = JsonCodec.of(JsonCodecs.STRING::encode,
            in -> in.value() instanceof JsonPrimitive channel ? channel.getAsString() : null);

    public static final JsonCodec<BedrockRenderController.Color> COLOR = JsonCodec.object(
            CHANNEL.optionalFieldOf("r", BedrockRenderController.Color::red),
            CHANNEL.optionalFieldOf("g", BedrockRenderController.Color::green),
            CHANNEL.optionalFieldOf("b", BedrockRenderController.Color::blue),
            CHANNEL.optionalFieldOf("a", BedrockRenderController.Color::alpha),
            BedrockRenderController.Color::new);
}
