package org.cube.converter.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cube.converter.resource.EntityLayers;
import org.cube.converter.resource.PackManifest;
import org.cube.converter.resource.ResourceLibrary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
        for (var file : documents.getAsJsonArray("geometry"))
            // ResourceStack sorts paths lexically. Preserve the order of the already layered documents.
            files.put(String.format(Locale.ROOT, "%08d", files.size()), file.getAsJsonObject());
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 0), "1"), List.of());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, files)));
        var resolved = new JsonObject();
        for (var id : documents.getAsJsonArray("inherited"))
            library.geometry(id.getAsString()).ifPresent(model -> resolved.add(id.getAsString(), model.compile()));
        result.add("geometry", resolved);
        return result;
    }
}
