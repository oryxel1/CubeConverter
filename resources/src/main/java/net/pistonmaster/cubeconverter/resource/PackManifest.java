package net.pistonmaster.cubeconverter.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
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

    /**
     * Order a server stack from highest to lowest priority. Dependencies outside the negotiated
     * stack and self references are ignored. Always take the earliest eligible server entry.
     */
    public static <T> List<T> orderTopToBottom(List<T> packs, Function<? super T, PackManifest> manifest) {
        var entries = List.copyOf(packs);
        var graphs = entries.stream().map(manifest).toList();
        var indexes = new HashMap<Id, Integer>();
        for (int i = 0; i < graphs.size(); i++) indexes.putIfAbsent(graphs.get(i).id, i);

        var edges = new ArrayList<HashSet<Integer>>(entries.size());
        var incoming = new int[entries.size()];
        for (int i = 0; i < graphs.size(); i++) {
            var targets = new HashSet<Integer>();
            for (var dependency : graphs.get(i).dependencies) {
                var target = indexes.get(dependency);
                if (target != null && target != i && targets.add(target)) incoming[target]++;
            }
            edges.add(targets);
        }

        var ready = new PriorityQueue<Integer>();
        for (int i = 0; i < incoming.length; i++) if (incoming[i] == 0) ready.add(i);
        var ordered = new ArrayList<T>(entries.size());
        while (!ready.isEmpty()) {
            int index = ready.remove();
            ordered.add(entries.get(index));
            for (int target : edges.get(index)) if (--incoming[target] == 0) ready.add(target);
        }
        if (ordered.size() != entries.size()) throw new IllegalStateException("Cyclic resource pack dependencies in server stack");
        return ordered;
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
