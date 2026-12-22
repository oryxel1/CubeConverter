package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.function.Consumer;

/** Writes one value into the caller's tree. */
public record JsonOutput(Consumer<JsonElement> sink, String path) {
    public void write(JsonElement value) {
        sink.accept(value);
    }

    public static Builder object() {
        return new Builder(new JsonObject());
    }

    /** Keep unrecognized fields on import and leave the original tree untouched. */
    public static Builder edit(JsonObject original) {
        return new Builder(original.deepCopy());
    }

    public static final class Builder {
        private final JsonObject object;

        private Builder(JsonObject object) { this.object = object; }

        /** Replace an object's owned fields, including any omitted by the new encoding. */
        public Builder replace(JsonObject fields, String... owned) {
            for (String name : owned) object.remove(name);
            fields.entrySet().forEach(entry -> object.add(entry.getKey(), entry.getValue()));
            return this;
        }

        public <T> Builder put(String name, JsonCodec<T> codec, T value) {
            codec.encode(new JsonOutput(element -> object.add(name, element), "$." + name), value);
            return this;
        }

        public <T> Builder putIfNonDefault(String name, JsonCodec<T> codec, T value, T fallback) {
            if (!Objects.equals(value, fallback)) return put(name, codec, value);
            object.remove(name);
            return this;
        }

        public JsonObject build() { return object; }
    }
}
