package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.function.Consumer;

/** Ordered edits on one detached document. A migration never mutates its input. */
public final class JsonMigration {
    private final Consumer<JsonObject> steps;

    private JsonMigration(Consumer<JsonObject> steps) { this.steps = steps; }

    public static JsonMigration start() { return new JsonMigration(object -> {}); }

    /** Custom steps can combine or split fields without copying the document again. */
    public JsonMigration then(Consumer<JsonObject> step) {
        return new JsonMigration(steps.andThen(step));
    }

    public JsonMigration rename(String from, String to) {
        return then(object -> {
            if (object.has(from)) object.add(to, object.remove(from));
        });
    }

    public JsonMigration defaultTo(String name, JsonElement value) {
        return then(object -> {
            if (!object.has(name)) object.add(name, value.deepCopy());
        });
    }

    public JsonMigration moveInto(String target, String... names) {
        var fields = names.clone();
        return then(object -> {
            var nested = object.has(target) ? object.getAsJsonObject(target) : new JsonObject();
            for (String name : fields) if (object.has(name)) nested.add(name, object.remove(name));
            object.add(target, nested);
        });
    }

    public JsonMigration within(String name, JsonMigration nested) {
        return then(object -> nested.steps.accept(object.getAsJsonObject(name)));
    }

    /** A local field always wins, even when it contains an explicit null. */
    public JsonMigration inherit(String array, String... names) {
        var fields = names.clone();
        return then(object -> {
            if (!object.has(array)) return;
            for (var item : object.getAsJsonArray(array)) {
                var child = item.getAsJsonObject();
                for (String name : fields)
                    if (!child.has(name) && object.has(name)) child.add(name, object.get(name).deepCopy());
            }
        });
    }

    /** Apply to each member of an optional array, retaining its original order. */
    public JsonMigration each(String name, JsonMigration migration) {
        return then(object -> {
            if (object.has(name)) for (var item : object.getAsJsonArray(name))
                migration.steps.accept(item.getAsJsonObject());
        });
    }

    public JsonObject apply(JsonObject source) {
        var result = source.deepCopy();
        steps.accept(result);
        return result;
    }
}
