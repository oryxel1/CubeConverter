package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolve individual client entities without decoding or caching every actor in the stack. */
public final class EntityCatalog {
    private final Map<String, List<List<byte[]>>> sources = new LinkedHashMap<>();
    private final int[] target;

    /** Layers are in bottom-to-top order. The topmost declared minimum engine version caps selection. */
    public EntityCatalog(List<PackFiles<byte[]>> layers, String engineVersion) {
        int[] client = EntityLayers.engineVersion(new JsonPrimitive(engineVersion));
        target = effectiveVersion(layers, client);
        for (var layer : layers) {
            var local = new LinkedHashMap<String, List<byte[]>>();
            for (String path : layer.files("entity/", ".json")) {
                byte[] bytes = layer.get(path);
                var actor = entity(bytes);
                if (actor == null) continue;
                String name = actor.getAsJsonObject("description").get("identifier").getAsString();
                local.computeIfAbsent(name, ignored -> new ArrayList<>()).add(bytes);
            }
            local.forEach((name, files) -> sources.computeIfAbsent(name, ignored -> new ArrayList<>()).add(files));
        }
    }

    private static int[] effectiveVersion(List<PackFiles<byte[]>> layers, int[] client) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            byte[] manifest = layers.get(i).get("manifest.json");
            if (manifest == null || !(json(manifest).get("header") instanceof JsonObject header)
                    || !header.has("min_engine_version")) continue;
            var declared = EntityLayers.engineVersion(header.get("min_engine_version"));
            return Arrays.compare(declared, client) <= 0 ? declared : client;
        }
        return client;
    }

    private static JsonObject json(byte[] bytes) {
        return PackJson.object(new String(bytes, StandardCharsets.UTF_8));
    }

    private static JsonObject entity(byte[] bytes) {
        return json(bytes).getAsJsonObject("minecraft:client_entity");
    }

    public JsonObject resolve(String identifier) {
        var result = new EntityLayers(target);
        for (var files : sources.getOrDefault(identifier, List.of()))
            result.add(files.stream().map(EntityCatalog::entity).toList());
        return result.result();
    }
}
