package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;

/** Allow comments through the end of the document while still rejecting a second root. */
public final class PackJson {
    private PackJson() {}

    // Use Gson's tree reader directly so browser builds don't need reflective JVM adapters.
    private static <T extends JsonElement> T read(String text, Class<T> type) {
        try (var reader = new JsonReader(new StringReader(text.trim()))) {
            reader.setStrictness(Strictness.LENIENT);
            var value = JsonParser.parseReader(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new JsonSyntaxException("Multiple JSON roots");
            if (value.isJsonNull()) return null;
            if (!type.isInstance(value)) throw new JsonSyntaxException("Unexpected JSON root");
            return type.cast(value);
        } catch (IOException error) {
            throw new JsonSyntaxException(error);
        }
    }

    public static JsonObject object(String text) { return read(text, JsonObject.class); }
    static JsonArray array(String text) { return read(text, JsonArray.class); }
}
