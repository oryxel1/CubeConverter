package net.pistonmaster.cubeconverter.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Resolve nested render arrays before evaluating layer expressions. */
public final class RenderArrays {
    private RenderArrays() {}

    @FunctionalInterface
    public interface Names<E extends Exception> {
        String evaluate(String source) throws E;
    }

    public static <E extends Exception> Map<String, String[]> resolve(Map<String, List<String>> definitions,
                                                                     Names<E> names) throws E {
        var arrays = new LinkedHashMap<String, String[]>();
        if (!definitions.isEmpty()) {
            var resolver = new ArrayResolver<>(definitions, names);
            for (var key : definitions.keySet()) arrays.put(key, resolver.resolve(key, 0));
        }
        return arrays;
    }

    public static String key(String name) {
        return name.regionMatches(true, 0, "array.", 0, 6) ? name.substring(6) : name;
    }

    private static final class ArrayResolver<E extends Exception> {
        private final Map<String, List<String>> definitions;
        private final Map<String, String> keys = new HashMap<>();
        private final Map<String, String[]> resolved = new HashMap<>();
        private final Names<E> names;
        // Bound extra slots copied through references, including repeated doubling.
        private int remaining = 65536;

        ArrayResolver(Map<String, List<String>> definitions, Names<E> names) {
            this.definitions = definitions;
            this.names = names;
            for (String key : definitions.keySet()) keys.put(key.toLowerCase(Locale.ROOT), key);
        }

        String[] resolve(String name, int depth) throws E {
            if (resolved.containsKey(name)) {
                var values = resolved.get(name);
                if (values == null) throw new IllegalArgumentException("Cyclic render array " + name);
                return values;
            }
            if (depth >= 64) throw new IllegalArgumentException("Excessive render array nesting");
            resolved.put(name, null);
            var result = new ArrayList<String>();
            for (String source : definitions.get(name)) {
                String token = source.trim();
                String target = token.regionMatches(true, 0, "array.", 0, 6)
                        ? keys.get(token.substring(6).toLowerCase(Locale.ROOT)) : null;
                if (target == null) {
                    result.add(names.evaluate(source));
                } else {
                    var nested = resolve(target, depth + 1);
                    remaining -= nested.length;
                    if (remaining < 0) throw new IllegalArgumentException("Excessive render array expansion");
                    Collections.addAll(result, nested);
                }
            }
            var values = result.toArray(String[]::new);
            resolved.put(name, values);
            return values;
        }
    }
}
