package net.pistonmaster.cubeconverter.resource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Physical edits over a directory of the original store, without reading untouched assets. */
final class PackOverlay<T> implements PackFiles<T> {
    private final PackFiles<T> base;
    private final String prefix;
    private final Map<String, T> edits = new ConcurrentHashMap<>();

    PackOverlay(PackFiles<T> base, String prefix) {
        checkPath(prefix);
        this.base = base;
        this.prefix = prefix;
    }

    // A directory-backed store can interpret aliases that a map treats as distinct keys.
    private static void checkPath(String path) {
        if (path.startsWith("/") || path.contains("\\") || path.contains("//")
                || path.startsWith("../") || path.contains("/../") || path.endsWith("/..") || path.equals("..")
                || path.startsWith("./") || path.contains("/./") || path.endsWith("/.") || path.equals(".")) {
            throw new IllegalArgumentException("Expected a relative pack path: " + path);
        }
    }

    @Override public T get(String path) {
        checkPath(path);
        T edit = edits.get(path);
        return edit != null ? edit : base.get(prefix + path);
    }

    @Override public boolean contains(String path) {
        checkPath(path);
        return edits.containsKey(path) || base.contains(prefix + path);
    }

    @Override public List<String> files() {
        if (prefix.isEmpty() && edits.isEmpty()) return base.files();
        var names = new LinkedHashSet<String>();
        for (String file : base.files()) if (file.startsWith(prefix)) names.add(file.substring(prefix.length()));
        names.addAll(edits.keySet());
        return List.copyOf(names);
    }

    @Override public boolean put(String path, T value) {
        boolean existed = contains(path);
        edits.put(path, value);
        return existed;
    }

    PackFiles<T> effectiveSource() {
        return edits.isEmpty() && prefix.isEmpty() ? base : this;
    }
}
