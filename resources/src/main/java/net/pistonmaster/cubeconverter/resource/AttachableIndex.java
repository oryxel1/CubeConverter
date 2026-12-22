package net.pistonmaster.cubeconverter.resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** Index resolved definitions in pack order. The caller supplies canonical item and attachable IDs. */
public final class AttachableIndex<T> {
    private record Binding<T>(T value, String condition) {}

    private final Map<String, List<Binding<T>>> bindings = new HashMap<>();
    private final Map<String, T> defaults = new HashMap<>();

    public AttachableIndex(Map<String, T> definitions, Function<T, Map<String, String>> items) {
        definitions.forEach((id, definition) -> {
            var conditions = items.apply(definition);
            if (conditions.isEmpty()) defaults.put(id, definition);
            conditions.forEach((item, expression) -> bindings.computeIfAbsent(item, key -> new ArrayList<>())
                    .add(new Binding<>(definition, expression)));
        });
    }

    /** Last matching explicit definition wins. Only unbound definitions can act as a fallback. */
    public T select(String item, Predicate<String> condition) {
        T selected = defaults.get(item);
        for (var binding : bindings.getOrDefault(item, List.of())) {
            if (binding.condition().isEmpty() || condition.test(binding.condition())) selected = binding.value();
        }
        return selected;
    }

    /** For a known attachable, find the first active item in authored order. */
    public static String activeItem(Map<String, String> bindings, Predicate<String> condition) {
        for (var entry : bindings.entrySet()) {
            if (entry.getValue().isBlank() || condition.test(entry.getValue())) return entry.getKey();
        }
        return null;
    }
}
