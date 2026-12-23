package net.pistonmaster.cubeconverter.resource;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Resolve physical archive paths before packs are combined in dependency order. */
public final class PackLayout {
    private static final String SUBPACKS = "subpacks/";
    private final String folder;
    private final String prefix;

    public PackLayout(String folder) {
        if (!folder.isEmpty()) for (String part : folder.split("/", -1)) {
            if (part.isEmpty() || part.contains("\\") || part.equals(".") || part.equals(".."))
                throw new IllegalArgumentException("Invalid subpack folder");
        }
        this.folder = folder;
        this.prefix = folder.isEmpty() ? "" : SUBPACKS + folder + "/";
    }

    public String folder() {
        return folder;
    }

    public static String normalize(String path) {
        return path.replace('\\', '/').replaceAll("/{2,}", "/");
    }

    static String manifest(PackFiles<?> files) {
        if (files.contains("manifest.json")) return "manifest.json";
        if (files.contains("pack_manifest.json")) return "pack_manifest.json";
        return wrappedManifest(files.files());
    }

    /** Prefer the root. A wrapped pack must have exactly one manifest. Loose files have none. */
    public static String manifest(Collection<String> paths) {
        if (paths.contains("manifest.json")) return "manifest.json";
        if (paths.contains("pack_manifest.json")) return "pack_manifest.json";
        return wrappedManifest(paths);
    }

    private static String wrappedManifest(Collection<String> paths) {
        String found = null;
        for (String path : paths) {
            if (!path.endsWith("/manifest.json") && !path.endsWith("/pack_manifest.json")) continue;
            if (found != null) throw new IllegalArgumentException("Ambiguous pack root");
            found = path;
        }
        return found;
    }

    public String physicalPath(String path) {
        if (path.startsWith(SUBPACKS)) throw new IllegalArgumentException("Reserved subpack path: " + path);
        return prefix + path;
    }

    /** Look up the selected variant first. Null means the file is absent. */
    public <T> T get(String path, Function<String, T> read) {
        if (path.startsWith(SUBPACKS)) return null;
        if (!prefix.isEmpty()) {
            T selected = read.apply(prefix + path);
            if (selected != null) return selected;
        }
        return read.apply(path);
    }

    /** Map effective file names to their source paths, retaining root order on overrides. */
    public Map<String, String> files(Collection<String> paths) {
        var visible = new LinkedHashMap<String, String>();
        for (String path : paths) if (!path.startsWith(SUBPACKS)) visible.put(path, path);
        if (!prefix.isEmpty()) for (String path : paths) {
            if (!path.startsWith(prefix)) continue;
            String name = path.substring(prefix.length());
            if (!name.startsWith(SUBPACKS)) visible.put(name, path);
        }
        return visible;
    }
}
