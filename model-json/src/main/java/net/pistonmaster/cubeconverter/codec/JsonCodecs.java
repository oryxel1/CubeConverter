package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public final class JsonCodecs {
    private JsonCodecs() {}

    public static final JsonDecoder<JsonInput> INPUT = in -> in;
    public static final JsonCodec<JsonElement> JSON = JsonCodec.of(JsonOutput::write, JsonInput::value);
    /** Gson coercions for fields that also accept numeric strings or non-string primitives. */
    public static final JsonDecoder<String> TEXT = JsonDecoder.of(in -> in.required().getAsString());
    public static final JsonDecoder<Float> NUMBER = JsonDecoder.of(in -> {
        float value = in.required().getAsFloat();
        if (!Float.isFinite(value)) throw in.expected("finite number");
        return value;
    });

    public static <E extends Enum<E>> JsonCodec<E> lowerCaseEnum(Class<E> type) {
        return STRING.xmap(value -> Enum.valueOf(type, value.toUpperCase(Locale.ROOT)),
                value -> value.name().toLowerCase(Locale.ROOT));
    }

    public record Strings(JsonCodec<String> codec) implements JsonCodec<String> {
        public String decode(JsonInput in) { return codec.decode(in); }
        public void encode(JsonOutput out, String value) { codec.encode(out, value); }

        public Strings nonEmpty() { return length(1, Integer.MAX_VALUE); }
        public Strings length(int min, int max) {
            var bounds = new SizeRange(min, max);
            return new Strings(validate(s -> s.length() >= bounds.min() && s.length() <= bounds.max(),
                    "Expected string length in [" + min + ", " + max + "]"));
        }
        public Strings matching(Pattern pattern) {
            return new Strings(validate(s -> pattern.matcher(s).matches(), "Expected string matching " + pattern));
        }
    }

    public record Numbers<N extends Number & Comparable<N>>(JsonCodec<N> codec) implements JsonCodec<N> {
        public N decode(JsonInput in) { return codec.decode(in); }
        public void encode(JsonOutput out, N value) { codec.encode(out, value); }

        public Numbers<N> positive() { return new Numbers<>(validate(n -> n.doubleValue() > 0, "Expected positive number")); }
        public Numbers<N> nonNegative() { return new Numbers<>(validate(n -> n.doubleValue() >= 0, "Expected non-negative number")); }

        public Numbers<N> range(N min, N max) {
            check(min, max);
            return new Numbers<>(validate(n -> n.doubleValue() >= min.doubleValue() && n.doubleValue() <= max.doubleValue(),
                    "Expected number in [" + min + ", " + max + "]"));
        }

        public Numbers<N> clamped(N min, N max) {
            check(min, max);
            return new Numbers<>(normalized(n -> {
                if (!Double.isFinite(n.doubleValue())) throw new IllegalArgumentException("Expected finite number");
                return n.compareTo(min) < 0 ? min : n.compareTo(max) > 0 ? max : n;
            }));
        }

        private void check(N min, N max) {
            if (!(min.doubleValue() <= max.doubleValue())) throw new IllegalArgumentException("Invalid range");
        }
    }

    public static final Strings STRING = new Strings(primitive("string", JsonPrimitive::isString,
            JsonPrimitive::getAsString, JsonPrimitive::new));
    public static final JsonCodec<Boolean> BOOLEAN = primitive("boolean", JsonPrimitive::isBoolean,
            JsonPrimitive::getAsBoolean, JsonPrimitive::new);
    public static final Numbers<Integer> INT = new Numbers<Integer>(primitive("integer", JsonPrimitive::isNumber,
            value -> value.getAsBigDecimal().intValueExact(), JsonPrimitive::new));
    public static final Numbers<Float> FLOAT = new Numbers<>(primitive("number", JsonPrimitive::isNumber,
            JsonPrimitive::getAsFloat, JsonPrimitive::new).validate(Float::isFinite, "Expected finite number"));

    public static final Numbers<Double> DOUBLE = new Numbers<>(primitive("number", JsonPrimitive::isNumber,
            JsonPrimitive::getAsDouble, JsonPrimitive::new).validate(Double::isFinite, "Expected finite number"));

    public static final JsonCodec<UUID> UUID_VALUE = STRING.comapFlatMap(text -> {
        try {
            return DecodeResult.success(UUID.fromString(text));
        } catch (IllegalArgumentException invalid) {
            return DecodeResult.error("Expected UUID, found " + text);
        }
    }, UUID::toString);
    public static JsonCodec<Float> clamped(float min, float max) { return FLOAT.clamped(min, max); }
    public static JsonCodec<Integer> range(int min, int max) { return INT.range(min, max); }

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
