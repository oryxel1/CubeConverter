package net.pistonmaster.cubeconverter.render;

import java.util.ArrayDeque;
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
            for (var key : definitions.keySet()) arrays.put(key, resolver.resolve(key));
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

        private static final class Frame {
            final String name;
            final List<String> values = new ArrayList<>();
            int next;

            Frame(String name) {
                this.name = name;
            }
        }

        String[] resolve(String name) throws E {
            if (resolved.containsKey(name)) return resolved.get(name);
            var stack = new ArrayDeque<Frame>();
            stack.push(new Frame(name));
            resolved.put(name, null);
            while (!stack.isEmpty()) {
                var frame = stack.peek();
                var sources = definitions.get(frame.name);
                if (frame.next == sources.size()) {
                    resolved.put(frame.name, frame.values.toArray(String[]::new));
                    stack.pop();
                    continue;
                }
                String source = sources.get(frame.next);
                String token = source.trim();
                String target = token.regionMatches(true, 0, "array.", 0, 6)
                        ? keys.get(token.substring(6).toLowerCase(Locale.ROOT)) : null;
                if (target == null) {
                    frame.values.add(names.evaluate(source));
                } else if (!resolved.containsKey(target)) {
                    // Resume at the same reference once its values are available.
                    resolved.put(target, null);
                    stack.push(new Frame(target));
                    continue;
                } else {
                    var nested = resolved.get(target);
                    if (nested == null) throw new IllegalArgumentException("Cyclic render array " + target);
                    remaining -= nested.length;
                    if (remaining < 0) throw new IllegalArgumentException("Excessive render array expansion");
                    Collections.addAll(frame.values, nested);
                }
                frame.next++;
            }
            return resolved.get(name);
        }
    }
}
