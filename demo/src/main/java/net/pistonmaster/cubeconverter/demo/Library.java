package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.resource.EntityLayers;
import net.pistonmaster.cubeconverter.resource.PackManifest;
import net.pistonmaster.cubeconverter.resource.ResourceLibrary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Inputs are already in dependency order, with shadowed paths removed by ResourceStack. */
final class Library {
    private Library() {}

    static JsonObject resolve(String input) {
        var documents = JsonParser.parseString(input).getAsJsonObject();
        var result = new JsonObject();
        var actors = new LinkedHashMap<String, EntityLayers>();
        for (var group : documents.getAsJsonArray("actors")) {
            var candidates = new LinkedHashMap<String, List<JsonObject>>();
            for (var doc : group.getAsJsonArray()) {
                for (String kind : List.of("minecraft:client_entity", "minecraft:attachable")) {
                    var value = doc.getAsJsonObject().getAsJsonObject(kind);
                    if (value == null) continue;
                    String key = kind + "/" + value.getAsJsonObject("description").get("identifier").getAsString();
                    candidates.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
                }
            }
            candidates.forEach((id, values) -> actors.computeIfAbsent(id,
                    k -> new EntityLayers(new int[]{1, 26, 70})).add(values));
        }
        var entities = new JsonArray();
        actors.forEach((key, layers) -> {
            var doc = new JsonObject();
            if (layers.result() != null) {
                doc.add(key.substring(0, key.indexOf('/')), layers.result());
                entities.add(doc);
            }
        });
        result.add("actors", entities);
        var files = new LinkedHashMap<String, JsonObject>();
        var geometries = new LinkedHashSet<String>();
        var clips = new LinkedHashSet<String>();
        for (var file : documents.getAsJsonArray("files")) {
            var doc = file.getAsJsonObject();
            // ResourceStack sorts paths lexically. Preserve the order of the already layered documents.
            files.put(String.format(Locale.ROOT, "%08d", files.size()), doc);
            if (doc.get("minecraft:geometry") instanceof JsonArray models) {
                for (var model : models)
                    geometries.add(model.getAsJsonObject().getAsJsonObject("description").get("identifier").getAsString());
            }
            for (String key : doc.keySet())
                if (key.startsWith("geometry.")) geometries.add(key.split(":geometry[.]", 2)[0]);
            if (doc.get("animations") instanceof JsonObject animations) clips.addAll(animations.keySet());
        }
        var manifest = new PackManifest(new PackManifest.Id(UUID.fromString("00000000-0000-0000-0000-000000000000"), "1"), List.of());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, files)));
        var resolved = new JsonObject();
        for (var id : geometries) {
            var doc = library.find("geometry", id).orElseThrow().value();
            if (doc.has("minecraft:geometry") || doc.has(id)) resolved.add(id, doc);
            else library.geometry(id).ifPresent(model -> {
                var compiled = model.toJson();
                compiled.addProperty("studio:legacy", true);
                resolved.add(id, compiled);
            });
        }
        result.add("geometry", resolved);
        var animations = new JsonObject();
        var controllers = new JsonObject();
        var renders = new JsonObject();
        var versions = new JsonObject();
        if (documents.get("references") instanceof JsonArray references) {
            clips.clear();
            for (var reference : references) {
                String id = reference.getAsString();
                clips.add(id);
                library.find("render_controllers", id).ifPresent(def -> renders.add(id, def.value()));
                library.find("animation_controllers", id).ifPresent(def -> {
                    controllers.add(id, def.value());
                    var doc = files.get(def.path());
                    versions.addProperty(id, doc.has("format_version") ? doc.get("format_version").getAsString() : "1.10.0");
                });
            }
        }
        for (var id : clips) library.find("animations", id).ifPresent(def -> animations.add(id, def.value()));
        result.add("clips", animations);
        result.add("controllers", controllers);
        result.add("render_controllers", renders);
        result.add("versions", versions);
        return result;
    }
}
