package net.pistonmaster.cubeconverter.resource;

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
    }

    public PackManifest {
        Objects.requireNonNull(id);
        dependencies = List.copyOf(dependencies);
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
