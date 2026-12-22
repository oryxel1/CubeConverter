package net.pistonmaster.cubeconverter.resource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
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
        record Frame(Id id, Iterator<Id> dependencies) {}
        var path = new ArrayDeque<Frame>();
        for (var pack : packs) {
            if (visited.putIfAbsent(pack.id, false) != null) continue;
            path.push(new Frame(pack.id, pack.dependencies.iterator()));
            while (!path.isEmpty()) {
                var current = path.peek();
                if (!current.dependencies.hasNext()) {
                    visited.put(current.id, true);
                    result.add(path.pop().id);
                    continue;
                }
                var id = current.dependencies.next();
                var dependency = index.get(id);
                if (dependency == null) throw new IllegalArgumentException("Missing dependency " + id);
                var done = visited.putIfAbsent(id, false);
                if (Boolean.FALSE.equals(done)) throw new IllegalArgumentException("Cyclic dependency " + id);
                if (done == null) path.push(new Frame(id, dependency.dependencies.iterator()));
            }
        }
        return List.copyOf(result);
    }
}
