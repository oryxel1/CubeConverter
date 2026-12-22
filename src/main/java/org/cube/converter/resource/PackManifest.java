package org.cube.converter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record PackManifest(Id id, List<Id> dependencies) {
    public record Id(UUID uuid, String version) {
        public Id {
            Objects.requireNonNull(uuid);
            if (version.isBlank()) throw new IllegalArgumentException("Empty version");
        }

        static Id read(JsonObject object) {
            var uuid = UUID.fromString(object.get("uuid").getAsString());
            var value = object.get("version");
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString())
                return new Id(uuid, value.getAsString());
            var parts = value.getAsJsonArray();
            if (parts.size() != 3) throw new IllegalArgumentException("Expected three version numbers");
            return new Id(uuid, part(parts.get(0)) + "." + part(parts.get(1)) + "." + part(parts.get(2)));
        }

        private static int part(JsonElement value) {
            if (!value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Invalid version");
            int number = value.getAsBigDecimal().intValueExact();
            if (number < 0) throw new IllegalArgumentException("Negative version");
            return number;
        }
    }

    public PackManifest {
        Objects.requireNonNull(id);
        dependencies = List.copyOf(dependencies);
    }

    /** Script module dependencies belong to the script host, not the pack graph. */
    public static PackManifest read(JsonObject manifest) {
        var dependencies = new ArrayList<Id>();
        if (manifest.has("dependencies")) for (var entry : manifest.getAsJsonArray("dependencies")) {
            var dependency = entry.getAsJsonObject();
            if (!dependency.has("module_name")) dependencies.add(Id.read(dependency));
        }
        return new PackManifest(Id.read(manifest.getAsJsonObject("header")), dependencies);
    }

    /** Input order breaks ties between independent packs. Later packs override earlier ones. */
    public static List<Id> order(List<PackManifest> packs) {
        var index = new LinkedHashMap<Id, PackManifest>();
        for (var pack : packs)
            if (index.putIfAbsent(pack.id, pack) != null)
                throw new IllegalArgumentException("Duplicate active pack " + pack.id.uuid);
        var result = new ArrayList<Id>();
        var visited = new HashMap<Id, Boolean>();
        for (var pack : packs) visit(pack.id, index, visited, result, 0);
        return List.copyOf(result);
    }

    private static void visit(Id id, Map<Id, PackManifest> index, Map<Id, Boolean> visited, List<Id> result, int depth) {
        if (depth >= 256) throw new IllegalArgumentException("Excessive dependency depth");
        var pack = index.get(id);
        if (pack == null) throw new IllegalArgumentException("Missing dependency " + id);
        var done = visited.putIfAbsent(id, false);
        if (Boolean.TRUE.equals(done)) return;
        if (done != null) throw new IllegalArgumentException("Cyclic dependency " + id);
        for (var dependency : pack.dependencies) visit(dependency, index, visited, result, depth + 1);
        visited.put(id, true);
        result.add(id);
    }
}
