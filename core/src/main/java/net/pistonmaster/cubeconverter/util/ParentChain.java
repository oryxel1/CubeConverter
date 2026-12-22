package net.pistonmaster.cubeconverter.util;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;

/** Collect a single inheritance path from child to root. The lookup decides how to handle missing parents. */
public final class ParentChain {
    private ParentChain() {}

    public static <K, T> List<T> collect(K start, Function<K, T> lookup, Function<T, K> parent,
                                          int maxDepth, String description) {
        var path = new ArrayList<T>();
        var seen = new HashSet<K>();
        for (K key = start; key != null; ) {
            if (!seen.add(key)) throw new IllegalArgumentException("Cyclic " + description + " at " + key);
            if (path.size() >= maxDepth) throw new IllegalArgumentException("Excessive " + description + " depth");
            var value = lookup.apply(key);
            if (value == null) break;
            path.add(value);
            key = parent.apply(value);
        }
        return List.copyOf(path);
    }
}
