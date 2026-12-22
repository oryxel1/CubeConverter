package net.pistonmaster.cubeconverter.resource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Stable depth-first order without recursive calls. Every dependency must be present. */
public final class DependencyOrder {
    private DependencyOrder() {}

    private record Frame<K>(K key, Iterator<K> children) {}

    public static <K> List<K> sort(Set<K> keys, Function<K, ? extends Iterable<K>> dependencies) {
        var result = new ArrayList<K>();
        var complete = new HashMap<K, Boolean>();
        var path = new ArrayDeque<Frame<K>>();
        for (var key : keys) {
            if (complete.putIfAbsent(key, false) != null) continue;
            path.push(new Frame<>(key, dependencies.apply(key).iterator()));
            while (!path.isEmpty()) {
                var current = path.peek();
                if (!current.children.hasNext()) {
                    complete.put(current.key, true);
                    result.add(path.pop().key);
                    continue;
                }
                var child = current.children.next();
                if (!keys.contains(child)) throw new IllegalArgumentException("Missing dependency " + child);
                var done = complete.putIfAbsent(child, false);
                if (Boolean.FALSE.equals(done)) throw new IllegalArgumentException("Cyclic dependency " + child);
                if (done == null) path.push(new Frame<>(child, dependencies.apply(child).iterator()));
            }
        }
        return List.copyOf(result);
    }
}
