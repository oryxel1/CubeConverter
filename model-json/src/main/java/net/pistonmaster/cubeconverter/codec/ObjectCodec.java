package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/** An object fragment whose omitted fields and aliases can safely be removed during edits. */
public interface ObjectCodec<T> extends JsonCodec<T> {
    Set<String> ownedFields();

    static <T> ObjectCodec<T> of(JsonCodec<T> codec, Set<String> fields) {
        var owned = Set.copyOf(fields);
        return new ObjectCodec<>() {
            public Set<String> ownedFields() { return owned; }
            public T decode(JsonInput input) { return codec.decode(input); }
            public void encode(JsonOutput output, T value) { codec.encode(output, value); }
        };
    }

    @Override
    default <U> ObjectCodec<U> xmap(Function<T, U> read, Function<U, T> write) {
        return of(JsonCodec.super.xmap(read, write), ownedFields());
    }

    @Override
    default <U> ObjectCodec<U> flatXmap(Function<T, DecodeResult<U>> read, Function<U, DecodeResult<T>> write) {
        return of(JsonCodec.super.flatXmap(read, write), ownedFields());
    }

    @Override
    default ObjectCodec<T> validate(Predicate<T> valid, String requirement) {
        return of(JsonCodec.super.validate(valid, requirement), ownedFields());
    }

    /** Compose independent fragments without adding a nested object to the wire format. */
    default <U, R> ObjectCodec<R> and(ObjectCodec<U> other, Function<R, T> left, Function<R, U> right,
                                      BiFunction<T, U, R> make) {
        return JsonCodec.object(inlineOf(left), other.inlineOf(right), make::apply);
    }

    default JsonCodec<Preserved<T>> preservingUnknown() {
        return preserving(ownedFields().toArray(String[]::new));
    }

    default JsonObject edit(JsonObject original, T value) {
        var builder = original == null ? JsonOutput.object() : JsonOutput.edit(original);
        return builder.replace(encode(value).getAsJsonObject(), ownedFields().toArray(String[]::new)).build();
    }

    default <O> MapCodec<O, T> inlineOf(Function<O, T> getter) {
        return JsonField.inline(this, getter);
    }
}
