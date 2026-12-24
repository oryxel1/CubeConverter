package net.pistonmaster.cubeconverter.resource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

public record PackManifest(Id id, List<Id> dependencies) {
    public record Id(UUID uuid, String version) {
        public static Id parse(String key) {
            int separator = key.indexOf('_');
            if (separator < 0) throw new IllegalArgumentException("Invalid pack key: " + key);
            return new Id(UUID.fromString(key.substring(0, separator)), key.substring(separator + 1));
        }

        @Override public String toString() { return uuid + "_" + version; }

        public Id {
            Objects.requireNonNull(uuid);
            if (version.isBlank()) throw new IllegalArgumentException("Empty version");
        }
    }

    public PackManifest {
        Objects.requireNonNull(id);
        dependencies = List.copyOf(dependencies);
    }

    /** A negotiated stack already specifies priority. Only standalone packs need dependency sorting. */
    public static <T> List<T> orderTopToBottom(List<T> packs, Function<? super T, PackManifest> manifest) {
        return List.copyOf(packs);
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
