package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Register typed fragments once, then construct a record of any arity with their readers. */
public final class CodecBuilder<T> {
    private final List<MapCodec<T, ?>> fields = new ArrayList<>();

    public <V> JsonDecoder<V> add(MapCodec<T, V> field) {
        fields.add(field);
        return field::read;
    }

    public ObjectCodec<T> build(JsonDecoder<T> read) {
        var schema = List.copyOf(fields);
        var names = new LinkedHashSet<String>();
        for (var field : schema) field.collectNames(names);
        return ObjectCodec.of(JsonCodec.of((out, value) -> {
            var object = new JsonObject();
            for (var field : schema) field.write(object, out.path(), value);
            out.write(object);
        }, JsonDecoder.object(read::decode)), names);
    }
}
