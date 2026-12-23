package net.pistonmaster.cubeconverter.resource;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Files with relative, slash-separated names. Missing files return null.
 * Values are shared by reference. Replace a value with put instead of mutating it in place.
 */
public interface PackFiles<T> {
    /** Bedrock short-name lookup order within one pack, including actor texture references. */
    List<String> TEXTURE_EXTENSIONS = List.of("tga", "png", "jpg", "jpeg");

    T get(String path);
    boolean contains(String path);
    List<String> files();

    /** Return true when replacing a visible file. Read-only stores may reject writes. */
    default boolean put(String path, T value) {
        throw new UnsupportedOperationException("Read-only pack");
    }

    default List<String> files(String prefix, String extension) {
        return files().stream().filter(path -> path.startsWith(prefix) && path.endsWith(extension)).toList();
    }

    default List<String> shallowFiles(String prefix, String extension) {
        return files(prefix, extension).stream().filter(path -> path.indexOf('/', prefix.length()) < 0).toList();
    }

    default String resolveTexture(String name) {
        return resolvePath(name, TEXTURE_EXTENSIONS.toArray(String[]::new));
    }

    /** Prefer an exact match, then try the supplied extensions in order. */
    default String resolvePath(String name, String... extensions) {
        if (contains(name)) return name;
        for (String extension : extensions) {
            String path = name + "." + extension;
            if (contains(path)) return path;
        }
        return null;
    }

    /** Complete pack, including unselected variants and edits in their physical locations. */
    default PackFiles<T> source() { return this; }

    default String selectedSubpack() { return ""; }

    /** Select a folder without consulting a manifest. The empty folder selects the base pack. */
    default PackView<T> select(String folder) {
        return new PackView<>(source(), new PackLayout(folder));
    }

    /** Expose a directory as a pack. Writes stay local to the new view. */
    default PackFiles<T> rootedAt(String prefix) {
        if (!prefix.isEmpty() && !prefix.endsWith("/")) throw new IllegalArgumentException("Expected a directory prefix");
        return new PackOverlay<>(this, prefix);
    }

    /** Wrap an existing map without copying its contents. Writes go to the supplied map. */
    static <T> PackFiles<T> of(Map<String, T> entries) {
        return new PackFiles<>() {
            public T get(String path) { return entries.get(path); }
            public boolean contains(String path) { return entries.containsKey(path); }
            public List<String> files() { return List.copyOf(entries.keySet()); }
            public List<String> files(String prefix, String extension) {
                return entries.keySet().stream().filter(path -> path.startsWith(prefix) && path.endsWith(extension)).toList();
            }
            public boolean put(String path, T value) { return entries.put(path, Objects.requireNonNull(value)) != null; }
        };
    }
}
