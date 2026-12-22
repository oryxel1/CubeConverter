package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

public interface JsonCodec<T> extends Codec<JsonInput, JsonOutput, T>, JsonDecoder<T> {
    static <T> JsonCodec<T> of(Encoder<JsonOutput, T> writer, JsonDecoder<T> reader) {
        return new JsonCodec<>() {
            public T decode(JsonInput input) { return reader.decode(input); }
            public void encode(JsonOutput output, T value) {
                if (value == null) throw new CodecException(output.path(), "Cannot encode null");
                writer.encode(output, value);
            }
        };
    }

    default JsonElement encode(T value) {
        var holder = new JsonElement[1];
        encode(new JsonOutput(element -> holder[0] = element, "$"), value);
        return holder[0];
    }

    @Override
    default <U> JsonCodec<U> xmap(Function<T, U> read, Function<U, T> write) {
        return of((out, value) -> encode(out, write.apply(value)),
                JsonDecoder.of(in -> read.apply(decode(in))));
    }

    default JsonCodec<T> validate(Predicate<T> valid, String requirement) {
        return of((out, value) -> {
            if (!valid.test(value)) throw new CodecException(out.path(), requirement);
            encode(out, value);
        }, in -> {
            var value = decode(in);
            if (!valid.test(value)) throw new CodecException(in.path(), requirement);
            return value;
        });
    }

    default JsonCodec<T> normalized(UnaryOperator<T> normalize) {
        return xmap(normalize, normalize);
    }

    default JsonCodec<Optional<T>> optional() {
        return of((out, value) -> {
            if (value.isPresent()) encode(out, value.get());
            else out.write(JsonNull.INSTANCE);
        }, in -> in.value() == null || in.value().isJsonNull() ? Optional.empty() : Optional.of(decode(in)));
    }

    @Override
    default JsonCodec<List<T>> list() { return sequence(false); }
    default JsonCodec<List<T>> singleOrList() { return sequence(true); }

    private JsonCodec<List<T>> sequence(boolean acceptSingle) {
        var elements = JsonDecoder.super.list();
        return of((out, values) -> {
            var array = new JsonArray();
            for (var value : values) encode(new JsonOutput(array::add, out.path() + "[" + array.size() + "]"), value);
            out.write(array);
        }, in -> {
            if (acceptSingle && !(in.value() instanceof JsonArray)) return List.of(decode(in));
            return elements.decode(in);
        });
    }

    default JsonCodec<Map<String, T>> map() {
        return of((out, values) -> {
            var object = new JsonObject();
            values.forEach((key, value) ->
                    encode(new JsonOutput(element -> object.add(key, element), out.path() + "." + key), value));
            out.write(object);
        }, members());
    }

    /** Select by the JSON shape on input and the model subtype on output. */
    static <T, A extends T, B extends T> JsonCodec<T> either(
            Predicate<JsonElement> first, Class<A> leftType, JsonCodec<A> left, Class<B> rightType, JsonCodec<B> right) {
        return of((out, value) -> {
            if (leftType.isInstance(value)) left.encode(out, leftType.cast(value));
            else if (rightType.isInstance(value)) right.encode(out, rightType.cast(value));
            else throw new CodecException(out.path(), "Unsupported value type");
        }, in -> first.test(in.value()) ? left.decode(in) : right.decode(in));
    }

    static <T> JsonCodec<T> lazy(Supplier<JsonCodec<T>> codec) {
        return of((out, value) -> codec.get().encode(out, value), in -> codec.get().decode(in));
    }

    @SafeVarargs
    private static <T> JsonCodec<T> composite(JsonDecoder<T> reader, JsonField<T, ?>... fields) {
        return of((out, value) -> {
            var object = new JsonObject();
            for (var field : fields) field.write(object, out.path(), value);
            out.write(object);
        }, reader);
    }

    private static void tupleInput(JsonInput in, int size) {
        if (in.array().size() != size) throw in.expected("array of length " + size);
    }

    private static <V> void append(JsonOutput out, JsonArray array, JsonCodec<V> codec, V value) {
        codec.encode(new JsonOutput(array::add, out.path() + "[" + array.size() + "]"), value);
    }

    @FunctionalInterface
    interface Constructor1<A, T> {
        T create(A a);
    }

    static <A, T> JsonCodec<T> object(
            JsonField<T, A> a,
            Constructor1<A, T> constructor) {
        return composite(in -> constructor.create(a.read(in)), a);
    }

    @FunctionalInterface
    interface Constructor2<A, B, T> {
        T create(A a, B b);
    }

    static <A, B, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            Constructor2<A, B, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in)), a, b);
    }

    static <A, B, T> JsonCodec<T> tuple(
            JsonCodec<A> a, Function<T, A> getA,
            JsonCodec<B> b, Function<T, B> getB,
            Constructor2<A, B, T> constructor) {
        return of((out, value) -> {
            var array = new JsonArray();
            append(out, array, a, getA.apply(value));
            append(out, array, b, getB.apply(value));
            out.write(array);
        }, in -> {
            tupleInput(in, 2);
            return constructor.create(a.decode(in.index(0)), b.decode(in.index(1)));
        });
    }

    @FunctionalInterface
    interface Constructor3<A, B, C, T> {
        T create(A a, B b, C c);
    }

    static <A, B, C, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            Constructor3<A, B, C, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in)), a, b, c);
    }

    static <A, B, C, T> JsonCodec<T> tuple(
            JsonCodec<A> a, Function<T, A> getA,
            JsonCodec<B> b, Function<T, B> getB,
            JsonCodec<C> c, Function<T, C> getC,
            Constructor3<A, B, C, T> constructor) {
        return of((out, value) -> {
            var array = new JsonArray();
            append(out, array, a, getA.apply(value));
            append(out, array, b, getB.apply(value));
            append(out, array, c, getC.apply(value));
            out.write(array);
        }, in -> {
            tupleInput(in, 3);
            return constructor.create(a.decode(in.index(0)), b.decode(in.index(1)), c.decode(in.index(2)));
        });
    }

    @FunctionalInterface
    interface Constructor4<A, B, C, D, T> {
        T create(A a, B b, C c, D d);
    }

    static <A, B, C, D, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            JsonField<T, D> d,
            Constructor4<A, B, C, D, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in), d.read(in)), a, b, c, d);
    }

    static <A, B, C, D, T> JsonCodec<T> tuple(
            JsonCodec<A> a, Function<T, A> getA,
            JsonCodec<B> b, Function<T, B> getB,
            JsonCodec<C> c, Function<T, C> getC,
            JsonCodec<D> d, Function<T, D> getD,
            Constructor4<A, B, C, D, T> constructor) {
        return of((out, value) -> {
            var array = new JsonArray();
            append(out, array, a, getA.apply(value));
            append(out, array, b, getB.apply(value));
            append(out, array, c, getC.apply(value));
            append(out, array, d, getD.apply(value));
            out.write(array);
        }, in -> {
            tupleInput(in, 4);
            return constructor.create(a.decode(in.index(0)), b.decode(in.index(1)), c.decode(in.index(2)), d.decode(in.index(3)));
        });
    }

    @FunctionalInterface
    interface Constructor5<A, B, C, D, E, T> {
        T create(A a, B b, C c, D d, E e);
    }

    static <A, B, C, D, E, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            JsonField<T, D> d,
            JsonField<T, E> e,
            Constructor5<A, B, C, D, E, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in), d.read(in), e.read(in)), a, b, c, d, e);
    }

    @FunctionalInterface
    interface Constructor6<A, B, C, D, E, F, T> {
        T create(A a, B b, C c, D d, E e, F f);
    }

    static <A, B, C, D, E, F, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            JsonField<T, D> d,
            JsonField<T, E> e,
            JsonField<T, F> f,
            Constructor6<A, B, C, D, E, F, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in), d.read(in), e.read(in), f.read(in)), a, b, c, d, e, f);
    }

    @FunctionalInterface
    interface Constructor7<A, B, C, D, E, F, G, T> {
        T create(A a, B b, C c, D d, E e, F f, G g);
    }

    static <A, B, C, D, E, F, G, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            JsonField<T, D> d,
            JsonField<T, E> e,
            JsonField<T, F> f,
            JsonField<T, G> g,
            Constructor7<A, B, C, D, E, F, G, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in), d.read(in), e.read(in), f.read(in), g.read(in)), a, b, c, d, e, f, g);
    }

    @FunctionalInterface
    interface Constructor8<A, B, C, D, E, F, G, H, T> {
        T create(A a, B b, C c, D d, E e, F f, G g, H h);
    }

    static <A, B, C, D, E, F, G, H, T> JsonCodec<T> object(
            JsonField<T, A> a,
            JsonField<T, B> b,
            JsonField<T, C> c,
            JsonField<T, D> d,
            JsonField<T, E> e,
            JsonField<T, F> f,
            JsonField<T, G> g,
            JsonField<T, H> h,
            Constructor8<A, B, C, D, E, F, G, H, T> constructor) {
        return composite(in -> constructor.create(a.read(in), b.read(in), c.read(in), d.read(in), e.read(in), f.read(in), g.read(in), h.read(in)), a, b, c, d, e, f, g, h);
    }
}
