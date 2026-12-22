package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@FunctionalInterface
public interface JsonDecoder<T> extends Decoder<JsonInput, T> {
    default T decode(JsonElement value) {
        return decode(value, "$");
    }

    default T decode(JsonElement value, String source) {
        return decode(new JsonInput(value, source));
    }

    default JsonDecoder<List<T>> list() {
        return in -> {
            int size = in.array().size();
            var values = new ArrayList<T>(size);
            for (int i = 0; i < size; i++) values.add(decode(in.index(i)));
            return List.copyOf(values);
        };
    }

    default JsonDecoder<Map<String, T>> members() {
        return in -> {
            var values = new LinkedHashMap<String, T>();
            for (String key : in.object().keySet()) values.put(key, in.get(key, this));
            return Collections.unmodifiableMap(values);
        };
    }

    static <T> JsonDecoder<T> of(Function<JsonInput, T> read) {
        return input -> {
            try {
                return read.apply(input);
            } catch (CodecException failure) {
                throw failure;
            } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
                throw new CodecException(input.path(), failure);
            }
        };
    }
}
