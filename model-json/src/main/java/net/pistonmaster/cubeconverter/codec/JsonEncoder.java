package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/** A projection to JSON, including formats that have no inverse. */
@FunctionalInterface
public interface JsonEncoder<T> extends Encoder<JsonOutput, T> {
    default JsonElement encode(T value) {
        var holder = new JsonElement[1];
        encode(new JsonOutput(element -> holder[0] = element, "$"), value);
        return holder[0];
    }

    default <U> JsonEncoder<U> contramap(Function<U, T> project) {
        return (out, value) -> encode(out, project.apply(value));
    }

    interface Field<O> {
        void write(JsonObject target, String path, O owner);

        default Field<O> omitIf(Predicate<O> omit) {
            return when(omit.negate());
        }

        default Field<O> when(Predicate<O> include) {
            return (target, path, owner) -> {
                if (include.test(owner)) write(target, path, owner);
            };
        }
    }

    default <O> Field<O> field(String name, Function<O, ? extends T> getter) {
        return (target, path, owner) -> encode(
                new JsonOutput(value -> target.add(name, value), path + "." + name), getter.apply(owner));
    }

    default <O> Field<O> optionalField(String name, Function<O, ? extends T> getter) {
        return defaultField(name, getter, null);
    }

    default <O> Field<O> defaultField(String name, Function<O, ? extends T> getter, T fallback) {
        return (target, path, owner) -> {
            T value = getter.apply(owner);
            if (!Objects.equals(value, fallback))
                encode(new JsonOutput(json -> target.add(name, json), path + "." + name), value);
        };
    }

    /** Fields are applied in declaration order, so explicit fields can override preserved extras. */
    default <O> Field<O> inline(Function<O, ? extends T> getter) {
        return (target, path, owner) -> encode(new JsonOutput(json -> {
            if (!(json instanceof JsonObject fields)) throw new CodecException(path, "Expected an object");
            fields.entrySet().forEach(entry -> target.add(entry.getKey(), entry.getValue()));
        }, path), getter.apply(owner));
    }

    @SafeVarargs
    static <T> JsonEncoder<T> object(Field<T>... fields) {
        var schema = fields.clone();
        return (out, value) -> {
            var object = new JsonObject();
            for (var field : schema) field.write(object, out.path(), value);
            out.write(object);
        };
    }

    default JsonEncoder<Iterable<? extends T>> elements() {
        return (out, values) -> {
            var array = new JsonArray();
            for (var value : values) encode(new JsonOutput(array::add, out.path() + "[" + array.size() + "]"), value);
            out.write(array);
        };
    }

    default JsonEncoder<Map<String, T>> map() {
        return keyed(Function.identity());
    }

    default <K> JsonEncoder<Map<K, T>> keyed(Function<K, String> keyName) {
        return (out, values) -> {
            var object = new JsonObject();
            values.forEach((key, value) -> {
                String name = keyName.apply(key);
                if (object.has(name)) throw new CodecException(out.path(), "Duplicate key " + name);
                encode(new JsonOutput(element -> object.add(name, element), out.path() + "." + name), value);
            });
            out.write(object);
        };
    }
}
