package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;

/** Selected definitions with inherited geometry compiled and controller versions retained. */
public record LibraryResult(List<JsonObject> actors, Map<String, Geometry> geometry, Map<String, JsonObject> clips,
                            Map<String, JsonObject> controllers, Map<String, JsonObject> renderControllers,
                            Map<String, String> versions) {
    public record Geometry(JsonObject document, boolean inherited) {}
}
