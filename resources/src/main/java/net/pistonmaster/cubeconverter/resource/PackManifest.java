package net.pistonmaster.cubeconverter.resource;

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
        return DependencyOrder.sort(index.keySet(), id -> index.get(id).dependencies);
    }
}
