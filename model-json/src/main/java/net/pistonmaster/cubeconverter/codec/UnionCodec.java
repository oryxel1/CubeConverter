package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/** Select alternatives by a discriminator or by wire shape. */
public final class UnionCodec {
    private UnionCodec() {}

    public static <V, T> JsonDecoder<T> dispatchedBy(String tag, Map<String, ? extends JsonDecoder<? extends V>> cases,
                                                     BiFunction<String, V, T> construct) {
        var variants = Map.copyOf(cases);
        return in -> {
            var key = in.field(tag);
            String name = JsonCodecs.STRING.decode(key);
            var decoder = variants.get(name);
            if (decoder == null) throw key.expected("known " + tag);
            return construct.apply(name, decoder.decode(in));
        };
    }

    /** Each branch reads the enclosing object. The selector supplies its tag on output. */
    public static <T> ObjectCodec<T> dispatchedBy(String tag, Function<T, String> select, Map<String, ? extends ObjectCodec<T>> variants) {
        Map<String, ObjectCodec<T>> cases = Map.copyOf(variants);
        var codec = JsonCodec.<T>of((out, value) -> {
            String name = select.apply(value);
            var branch = cases.get(name);
            if (branch == null) throw new CodecException(out.path() + "." + tag, "Unknown variant " + name);
            branch.encode(new JsonOutput(json -> {
                if (!(json instanceof JsonObject fields)) throw new CodecException(out.path(), "Expected an object");
                var result = fields.deepCopy();
                result.addProperty(tag, name);
                out.write(result);
            }, out.path()), value);
        }, JsonDecoder.dispatch(tag, cases));
        return ObjectCodec.of(codec, fields(tag, cases));
    }

    private static <T> Set<String> fields(String tag, Map<String, ObjectCodec<T>> cases) {
        var names = new LinkedHashSet<String>();
        names.add(tag);
        cases.values().forEach(branch -> names.addAll(branch.ownedFields()));
        return names;
    }

    /** Select by the JSON shape on input and the model subtype on output. */
    public static <T, A extends T, B extends T> JsonCodec<T> either(
            Predicate<JsonElement> first, Class<A> leftType, JsonCodec<A> left, Class<B> rightType, JsonCodec<B> right) {
        return JsonCodec.of((out, value) -> {
            if (leftType.isInstance(value)) left.encode(out, leftType.cast(value));
            else if (rightType.isInstance(value)) right.encode(out, rightType.cast(value));
            else throw new CodecException(out.path(), "Unsupported value type");
        }, in -> first.test(in.value()) ? left.decode(in) : right.decode(in));
    }
}
