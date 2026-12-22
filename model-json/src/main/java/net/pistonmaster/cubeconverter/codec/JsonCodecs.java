package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.function.Function;
import java.util.function.Predicate;

public final class JsonCodecs {
    private JsonCodecs() {}

    public static final JsonCodec<JsonElement> JSON = JsonCodec.of(JsonOutput::write, JsonInput::value);
    public static final JsonCodec<String> STRING = primitive("string", JsonPrimitive::isString,
            JsonPrimitive::getAsString, JsonPrimitive::new);
    public static final JsonCodec<Boolean> BOOLEAN = primitive("boolean", JsonPrimitive::isBoolean,
            JsonPrimitive::getAsBoolean, JsonPrimitive::new);
    public static final JsonCodec<Integer> INT = primitive("integer", JsonPrimitive::isNumber,
            value -> value.getAsBigDecimal().intValueExact(), JsonPrimitive::new);
    public static final JsonCodec<Float> FLOAT = primitive("number", JsonPrimitive::isNumber,
            JsonPrimitive::getAsFloat, JsonPrimitive::new).validate(Float::isFinite, "Expected finite number");

    public static JsonCodec<Float> clamped(float min, float max) {
        if (!(min <= max)) throw new IllegalArgumentException("Invalid range");
        return FLOAT.normalized(value -> Math.max(min, Math.min(max, value)));
    }

    public static JsonCodec<Integer> range(int min, int max) {
        if (min > max) throw new IllegalArgumentException("Invalid range");
        return INT.validate(value -> value >= min && value <= max, "Expected integer in [" + min + ", " + max + "]");
    }

    private static <T> JsonCodec<T> primitive(String name, Predicate<JsonPrimitive> accepts,
                                               Function<JsonPrimitive, T> read, Function<T, JsonPrimitive> write) {
        return JsonCodec.of((out, value) -> out.write(write.apply(value)), in -> {
            if (!(in.value() instanceof JsonPrimitive primitive) || !accepts.test(primitive)) throw in.expected(name);
            try {
                return read.apply(primitive);
            } catch (NumberFormatException | ArithmeticException invalid) {
                throw in.expected(name);
            }
        });
    }
}
