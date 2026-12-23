package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.Optional;

/** Documents in resolved pack order. An absent reference list selects all animations. */
public record LibraryInput(List<List<JsonObject>> actors, List<JsonObject> files, Optional<List<String>> references) {
    private static final JsonDecoder<JsonObject> DOCUMENT = JsonInput::object;

    public static final JsonDecoder<LibraryInput> DECODER = JsonDecoder.recordOf(
            DOCUMENT.list().list().required("actors"), DOCUMENT.list().required("files"),
            JsonCodecs.TEXT.list().map(Optional::of).when(JsonElement::isJsonArray, in -> Optional.empty())
                    .defaulted("references", Optional.empty()), LibraryInput::new);
}
