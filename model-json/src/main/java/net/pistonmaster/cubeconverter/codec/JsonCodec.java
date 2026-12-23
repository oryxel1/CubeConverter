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
        JsonDecoder<T> checked = JsonDecoder.of(reader::decode);
        return new JsonCodec<>() {
            public T decode(JsonInput input) { return checked.decode(input); }
            public void encode(JsonOutput output, T value) {
                if (value == null) throw new CodecException(output.path(), "Cannot encode null");
                try {
                    writer.encode(output, value);
                } catch (CodecException failure) {
                    throw failure;
                } catch (IllegalArgumentException | ArithmeticException failure) {
                    throw new CodecException(output.path(), failure);
                }
            }
        };
    }

    default JsonElement encode(T value) {
        var holder = new JsonElement[1];
        encode(new JsonOutput(element -> holder[0] = element, "$"), value);
        return holder[0];
    }

    /** Keep the authored object until a replacement is explicitly supplied. */
    default JsonCodec<Preserved<T>> preserving(String... owned) {
        String[] fields = owned.clone();
        return of((out, saved) -> {
            if (!saved.changed()) {
                out.write(saved.original());
                return;
            }
            encode(new JsonOutput(value -> {
                if (!(value instanceof JsonObject object)) throw new CodecException(out.path(), "Expected an object");
                out.write(JsonOutput.edit(saved.source).replace(object, fields).build());
            }, out.path()), saved.value());
        }, in -> new Preserved<>(decode(in), in.object().deepCopy(), false));
    }

    /** Values should be treated as immutable. Use withValue to commit edits. */
    final class Preserved<V> {
        private final V value;
        private final JsonObject source;
        private final boolean changed;

        private Preserved(V value, JsonObject source, boolean changed) {
            this.value = value;
            this.source = source;
            this.changed = changed;
        }

        public V value() { return value; }
        public JsonObject original() { return source.deepCopy(); }
        public boolean changed() { return changed; }
        public Preserved<V> withValue(V replacement) { return new Preserved<>(replacement, source, true); }
    }

    @Override
    default <U> JsonCodec<U> xmap(Function<T, U> read, Function<U, T> write) {
        return of((out, value) -> encode(out, write.apply(value)),
                JsonDecoder.of(in -> read.apply(decode(in))));
    }

    @Override
    default <U> JsonCodec<U> flatXmap(Function<T, DecodeResult<U>> read, Function<U, DecodeResult<T>> write) {
        return of((out, value) -> encode(out, converted(write.apply(value), out.path())),
                in -> {
                    var result = read.apply(decode(in));
                    for (var issue : result.diagnostics()) {
                        if (issue.severity() == Diagnostic.Severity.WARNING)
                            in.warn(issue.message());
                    }
                    return converted(result, in.path());
                });
    }

    private static <U> U converted(DecodeResult<U> result, String path) {
        if (!result.successful()) throw new CodecException(path, result.errors().get(0).message());
        return result.value();
    }

    @Override
    default <U> JsonCodec<U> comapFlatMap(Function<T, DecodeResult<U>> read, Function<U, T> write) {
        return flatXmap(read, value -> DecodeResult.success(write.apply(value)));
    }

    @Override
    default <U> JsonCodec<U> flatComapMap(Function<T, U> read, Function<U, DecodeResult<T>> write) {
        return flatXmap(value -> DecodeResult.success(read.apply(value)), write);
    }

    default <O> JsonField<O, T> fieldOf(String name, Function<O, T> getter) {
        return JsonField.field(name, this, getter);
    }

    default <O> JsonField<O, T> optionalFieldOf(String name, Function<O, T> getter) {
        return fieldOf(name, getter).optional();
    }

    @Override
    default JsonCodec<T> nullable() {
        var reader = JsonDecoder.super.nullable();
        return new JsonCodec<>() {
            public T decode(JsonInput input) { return reader.decode(input); }
            public void encode(JsonOutput output, T value) {
                if (value == null) output.write(JsonNull.INSTANCE);
                else JsonCodec.this.encode(output, value);
            }
        };
    }

    @Override
    default JsonCodec<T> validate(Predicate<T> valid, String requirement) {
        return of((out, value) -> {
            if (!valid.test(value)) throw new CodecException(out.path(), requirement + ", found " + value);
            encode(out, value);
        }, JsonDecoder.super.validate(valid, requirement));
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
    default JsonCodec<List<T>> list() { return list(0, Integer.MAX_VALUE); }

    @Override
    default JsonCodec<List<T>> listOfSize(int size) { return list(size, size); }

    @Override
    default JsonCodec<List<T>> list(int min, int max) {
        var bounds = new SizeRange(min, max);
        return sequence(JsonDecoder.super.list(min, max), bounds);
    }

    @Override
    default JsonCodec<List<T>> singleOrList() {
        return sequence(JsonDecoder.super.singleOrList(), new SizeRange(0, Integer.MAX_VALUE));
    }

    private JsonCodec<List<T>> sequence(JsonDecoder<List<T>> elements, SizeRange bounds) {
        return of((out, values) -> {
            bounds.check(values.size(), out.path());
            var array = new JsonArray();
            for (var value : values) encode(new JsonOutput(array::add, out.path() + "[" + array.size() + "]"), value);
            out.write(array);
        }, elements);
    }

    default JsonCodec<Map<String, T>> map() { return map(0, Integer.MAX_VALUE); }

    default JsonCodec<Map<String, T>> map(int min, int max) {
        var bounds = new SizeRange(min, max);
        return of((out, values) -> {
            bounds.check(values.size(), out.path());
            var object = new JsonObject();
            values.forEach((key, value) ->
                    encode(new JsonOutput(element -> object.add(key, element), out.path() + "." + key), value));
            out.write(object);
        }, members(min, max));
    }

    default <K> JsonCodec<Map<K, T>> mapKeys(JsonCodec<K> keys) {
        return of((out, values) -> {
            var object = new JsonObject();
            values.forEach((key, value) -> {
                var encoded = keys.encode(key);
                if (!encoded.isJsonPrimitive() || !encoded.getAsJsonPrimitive().isString())
                    throw new CodecException(out.path(), "Expected string map key");
                String name = encoded.getAsString();
                if (object.has(name)) throw new CodecException(out.path(), "Duplicate key " + name);
                encode(new JsonOutput(element -> object.add(name, element), out.path() + "." + name), value);
            });
            out.write(object);
        }, mapKeys(keys, Duplicate.REJECT));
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

    @SafeVarargs
    private static <T> JsonCodec<T> tupleOf(JsonDecoder<T> reader, Encoder<JsonOutput, T>... parts) {
        return of((out, value) -> {
            var array = new JsonArray();
            for (var part : parts) part.encode(new JsonOutput(array::add, out.path() + "[" + array.size() + "]"), value);
            out.write(array);
        }, in -> {
            if (in.array().size() != parts.length) throw in.expected("array of length " + parts.length);
            return reader.decode(in);
        });
    }

    private static <T, V> Encoder<JsonOutput, T> part(JsonCodec<V> codec, Function<T, V> get) {
        return (out, value) -> codec.encode(out, get.apply(value));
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
        return tupleOf(in -> constructor.create(
                a.decode(in.index(0)), b.decode(in.index(1))),
                part(a, getA), part(b, getB));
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
        return tupleOf(in -> constructor.create(
                a.decode(in.index(0)), b.decode(in.index(1)), c.decode(in.index(2))),
                part(a, getA), part(b, getB), part(c, getC));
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
        return tupleOf(in -> constructor.create(
                a.decode(in.index(0)), b.decode(in.index(1)), c.decode(in.index(2)), d.decode(in.index(3))),
                part(a, getA), part(b, getB), part(c, getC), part(d, getD));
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
